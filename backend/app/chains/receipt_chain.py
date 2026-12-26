"""LangGraph pipeline: vision-extract -> categorize -> anomaly-check.

The graph takes a base64-encoded receipt image and returns a structured
ScanResult. No OCR binary needed — the Groq vision model reads the image
directly.
"""
from __future__ import annotations

import json
from typing import TypedDict

from langchain_core.messages import HumanMessage, SystemMessage
from langchain_groq import ChatGroq
from langgraph.graph import END, StateGraph

from app.config import get_settings
from app.models.schemas import ExtractedReceipt, LineItem, ScanResult
from app.services.receipt_totals import normalize_adjustments, normalize_currency, parse_money

_settings = get_settings()

CATEGORIES = [
    "Food & Dining",
    "Groceries",
    "Transport",
    "Shopping",
    "Utilities",
    "Health",
    "Entertainment",
    "Travel",
    "Other",
]

_vision_llm = ChatGroq(
    model=_settings.GROQ_VISION_MODEL,
    api_key=_settings.GROQ_API_KEY,
    temperature=0,
)
_text_llm = ChatGroq(
    model=_settings.GROQ_TEXT_MODEL,
    api_key=_settings.GROQ_API_KEY,
    temperature=0,
)


class GraphState(TypedDict):
    image_b64: str
    category_avgs: dict[str, float]  # user's historical avg spend per category
    extracted: ExtractedReceipt
    result: ScanResult


def _extract_node(state: GraphState) -> dict:
    prompt = (
        "You are a receipt parser. Read this receipt image and return STRICT JSON "
        "with keys: merchant_name (string), receipt_date (YYYY-MM-DD or null), "
        "total_amount (number, the final amount paid), currency (3-letter code, default INR), "
        "items (array of {name, amount}: only the products or services bought, at their line price), "
        "tax_amount (number or null: all taxes and charges added on top of the items, e.g. GST, "
        "CGST+SGST, VAT, service charge, tip, packing or delivery charges, round-off added), "
        "discount_amount (positive number or null: all discounts, coupons, offers and round-off "
        "subtracted). Do NOT put tax, charge or discount lines in items. "
        "Return ONLY the JSON, no prose."
    )
    msg = HumanMessage(
        content=[
            {"type": "text", "text": prompt},
            {
                "type": "image_url",
                "image_url": {"url": f"data:image/jpeg;base64,{state['image_b64']}"},
            },
        ]
    )
    raw = _vision_llm.invoke([msg]).content
    data = _loads_json(raw)
    items, tax, discount = normalize_adjustments(
        data.get("items", []), data.get("tax_amount"), data.get("discount_amount")
    )
    extracted = ExtractedReceipt(
        merchant_name=data.get("merchant_name"),
        receipt_date=data.get("receipt_date") or None,
        total_amount=parse_money(data.get("total_amount")),
        currency=normalize_currency(data.get("currency")),
        items=[LineItem(**i) for i in items],
        tax_amount=tax,
        discount_amount=discount,
    )
    return {"extracted": extracted}


def _categorize_node(state: GraphState) -> dict:
    extracted = state["extracted"]
    if not extracted.items:
        return {"extracted": extracted}
    prompt = (
        f"Categorize each item into exactly one of: {', '.join(CATEGORIES)}.\n"
        f"Items: {json.dumps([i.name for i in extracted.items])}\n"
        'Return STRICT JSON: {"categories": ["cat1", "cat2", ...]} in the same order. '
        "Return ONLY the JSON."
    )
    raw = _text_llm.invoke([SystemMessage(content=prompt)]).content
    cats = _loads_json(raw).get("categories", [])
    for item, cat in zip(extracted.items, cats):
        item.category = cat if cat in CATEGORIES else "Other"
    return {"extracted": extracted}


def _anomaly_node(state: GraphState) -> dict:
    extracted = state["extracted"]
    avgs = state.get("category_avgs", {})
    limit = _settings.ANOMALY_ABSOLUTE_THRESHOLD
    is_inr = extracted.currency.upper() == "INR"
    flagged: list[str] = []
    for item in extracted.items:
        avg = avgs.get(item.category or "")
        if avg:
            # Enough history for this category: compare against the user's own norm.
            if item.amount > avg * 2:
                flagged.append(f"{item.name} (₹{item.amount:,.0f} vs avg ₹{avg:,.0f})")
        elif is_inr and item.amount > limit:
            # No history (e.g. a new user): fall back to an absolute threshold.
            flagged.append(f"{item.name} (₹{item.amount:,.0f}, above ₹{limit:,.0f} limit)")
    # The receipt total is checked on its own, so a large bill is caught even when
    # it is split across many small items or the items failed to parse.
    total = extracted.total_amount
    if is_inr and total and total > limit:
        flagged.append(f"receipt total ₹{total:,.0f}, above ₹{limit:,.0f} limit")
    result = ScanResult(
        **extracted.model_dump(),
        is_anomaly=bool(flagged),
        anomaly_reason="Unusually high: " + "; ".join(flagged) if flagged else None,
    )
    return {"result": result}


def _loads_json(raw: str) -> dict:
    raw = raw.strip()
    if raw.startswith("```"):
        raw = raw.split("```")[1].removeprefix("json").strip()
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        start, end = raw.find("{"), raw.rfind("}")
        return json.loads(raw[start : end + 1]) if start != -1 else {}


def _build_graph():
    g = StateGraph(GraphState)
    g.add_node("extract", _extract_node)
    g.add_node("categorize", _categorize_node)
    g.add_node("anomaly", _anomaly_node)
    g.set_entry_point("extract")
    g.add_edge("extract", "categorize")
    g.add_edge("categorize", "anomaly")
    g.add_edge("anomaly", END)
    return g.compile()


_graph = _build_graph()


def scan_receipt(image_b64: str, category_avgs: dict[str, float]) -> ScanResult:
    out = _graph.invoke({"image_b64": image_b64, "category_avgs": category_avgs})
    return out["result"]
