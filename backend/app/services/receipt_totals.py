"""Normalise the tax / discount part of an extracted receipt.

Kept free of LLM imports so it can be unit tested. The app compares
items + tax - discount against the printed total and warns on a mismatch, so
each rupee has to land in exactly one of those buckets.
"""
from __future__ import annotations

import re


# The first number in the string: digits with optional Indian/Western comma
# grouping and decimals. Matching the number (rather than deleting everything
# that isn't a digit or a dot) stops the dot in "Rs." being read as a decimal
# point: "Rs.450" is 450, not 0.45.
_NUMBER = re.compile(r"\d[\d,]*(?:\.\d+)?|(?<![A-Za-z])\.\d+")


def parse_money(value) -> float | None:
    """12, "12.50", "₹1,234.50", "Rs. 1,00,000.00", "- Rs. 120", "-40" -> float; else None."""
    if isinstance(value, bool) or value is None:
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        m = _NUMBER.search(value)
        if not m:
            return None
        amount = float(m.group().replace(",", ""))
        # A minus anywhere before the number ("-40", "- Rs. 120", "Rs.-40") makes it negative.
        return -amount if "-" in value[: m.start()] else amount
    return None


_SYMBOLS = {"$": "USD", "US$": "USD", "€": "EUR", "£": "GBP"}
_RUPEE_SPELLINGS = {"INR", "RS", "RS.", "₹", "RUPEE", "RUPEES", "INDIAN RUPEE", "INDIAN RUPEES"}


def normalize_currency(value) -> str:
    """The model is asked for a 3-letter code but sometimes copies what the
    receipt prints ("Rs.", "₹"). Map those to INR; anything else unreadable
    defaults to INR too, since that is the app's home currency. Without this,
    a currency of "Rs" would skip the INR-only spending limit entirely.
    """
    if not isinstance(value, str) or not value.strip():
        return "INR"
    code = value.strip().upper()
    if code in _RUPEE_SPELLINGS:
        return "INR"
    if code in _SYMBOLS:
        return _SYMBOLS[code]
    return code if len(code) == 3 and code.isalpha() else "INR"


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
