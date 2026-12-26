"""Normalise the tax / discount part of an extracted receipt.

Kept free of LLM imports so it can be unit tested. The app compares
items + tax - discount against the printed total and warns on a mismatch, so
each rupee has to land in exactly one of those buckets.
"""
from __future__ import annotations

import re


def parse_money(value) -> float | None:
    """12, 12.5, "12.50", "₹1,234.50", "-40" -> float; anything else -> None."""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        cleaned = re.sub(r"[^\d.\-]", "", value)
        try:
            return float(cleaned) if cleaned not in ("", "-", ".", "-.") else None
        except ValueError:
            return None
    return None


def normalize_adjustments(
    raw_items: list[dict], tax, discount
) -> tuple[list[dict], float | None, float | None]:
    """Returns (items, tax_amount, discount_amount).

    - Items without a readable amount are dropped (the total check then flags
      the gap instead of the whole scan failing).
    - Negative lines ("Discount -40", "Coupon -20") are discounts, not items:
      they move into discount_amount so nothing is counted twice.
    - discount_amount is always positive; a negative tax is treated as a discount.
    """
    items: list[dict] = []
    tax_amt = parse_money(tax) or 0.0
    disc_amt = abs(parse_money(discount) or 0.0)
    if tax_amt < 0:
        disc_amt += -tax_amt
        tax_amt = 0.0
    for item in raw_items or []:
        amount = parse_money(item.get("amount"))
        name = str(item.get("name") or "").strip()
        if amount is None or not name:
            continue
        if amount < 0:
            disc_amt += -amount
        elif amount > 0:
            items.append({"name": name, "amount": round(amount, 2)})
    return (
        items,
        round(tax_amt, 2) if tax_amt else None,
        round(disc_amt, 2) if disc_amt else None,
    )
