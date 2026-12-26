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
