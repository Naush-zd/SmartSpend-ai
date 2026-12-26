from app.services.receipt_totals import normalize_adjustments, parse_money


def test_parse_money():
    assert parse_money(12) == 12.0
    assert parse_money("₹1,234.50") == 1234.5
    assert parse_money("-40") == -40.0
    assert parse_money("n/a") is None
    assert parse_money(None) is None
    assert parse_money(True) is None


def test_tax_and_discount_pass_through():
    items, tax, disc = normalize_adjustments(
        [{"name": "Pizza", "amount": 400}, {"name": "Coke", "amount": "60"}], 23, 50
    )
    assert items == [{"name": "Pizza", "amount": 400.0}, {"name": "Coke", "amount": 60.0}]
    assert (tax, disc) == (23.0, 50.0)


def test_negative_lines_become_discount():
    items, tax, disc = normalize_adjustments(
        [{"name": "Pizza", "amount": 400}, {"name": "Coupon", "amount": -40}], None, -10
    )
    assert items == [{"name": "Pizza", "amount": 400.0}]
    assert tax is None
    assert disc == 50.0  # -10 reported discount (sign flipped) + 40 coupon line


def test_negative_tax_is_a_discount_and_unreadable_items_dropped():
    items, tax, disc = normalize_adjustments(
        [{"name": "Tea", "amount": 30}, {"name": "???", "amount": "illegible"}, {"name": "", "amount": 5}],
        -15, 0,
    )
    assert items == [{"name": "Tea", "amount": 30.0}]
    assert (tax, disc) == (None, 15.0)


# Currency: the INR-only spending limit must not be skipped because the model
# copied "Rs." or "₹" off the receipt instead of returning "INR".
import pytest

from app.services.receipt_totals import normalize_currency


@pytest.mark.parametrize("raw", ["INR", "inr", "Rs", "Rs.", "rs.", " ₹ ", "Rupees", "Indian Rupee", None, "", 5])
def test_rupee_spellings_become_inr(raw):
    assert normalize_currency(raw) == "INR"


@pytest.mark.parametrize("raw,code", [("USD", "USD"), ("usd", "USD"), ("eur", "EUR"), ("$", "USD"), ("€", "EUR")])
def test_real_codes_are_kept(raw, code):
    assert normalize_currency(raw) == code


def test_unreadable_currency_defaults_to_inr():
    assert normalize_currency("??") == "INR"


@pytest.mark.parametrize(
    "raw,expected",
    [
        ("Rs.450", 450.0),  # was 0.45: the dot in "Rs." was read as a decimal point
        ("Rs. 1,00,000.00", 100000.0),  # was None
        ("- Rs. 120.00", -120.0),  # was None
        ("Rs.-40", -40.0),
        ("INR 2,499", 2499.0),
        ("₹ 85,000", 85000.0),
        ("$12.50", 12.5),
        (".75", 0.75),
        ("free", None),
        ("Rs.", None),
    ],
)
def test_parse_money_with_currency_prefixes(raw, expected):
    assert parse_money(raw) == expected


def test_rs_prefixed_amounts_survive_normalisation():
    items, tax, disc = normalize_adjustments(
        [{"name": "Paneer Tikka", "amount": "Rs. 450.00"}, {"name": "Happy hour", "amount": "- Rs. 120.00"}],
        "Rs. 54.00",
        None,
    )
    assert items == [{"name": "Paneer Tikka", "amount": 450.0}]
    assert (tax, disc) == (54.0, 120.0)
