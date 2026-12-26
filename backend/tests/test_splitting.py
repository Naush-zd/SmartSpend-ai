import pytest

from app.services.splitting import (
    SplitError,
    build_shares,
    compute_owed,
    compute_paid,
    net_balances,
    simplify_debts,
    to_paise,
)

A, B, C, D = "a", "b", "c", "d"


def test_to_paise():
    assert to_paise(100) == 10000
    assert to_paise(0.1) == 10
    assert to_paise("33.33") == 3333
    with pytest.raises(SplitError):
        to_paise(33.333)


def test_equal_split_spreads_leftover_paise():
    owed = compute_owed(10000, "equal", [(A, None), (B, None), (C, None)])
    assert owed == {A: 3334, B: 3333, C: 3333}
    assert sum(owed.values()) == 10000


def test_exact_split_must_match_total():
    assert compute_owed(10000, "exact", [(A, 70), (B, 30)]) == {A: 7000, B: 3000}
    with pytest.raises(SplitError, match="add up"):
        compute_owed(10000, "exact", [(A, 70), (B, 20)])


def test_percent_split():
    owed = compute_owed(10000, "percent", [(A, 50), (B, 25), (C, 25)])
    assert owed == {A: 5000, B: 2500, C: 2500}
    owed = compute_owed(100, "percent", [(A, 33.33), (B, 33.33), (C, 33.34)])
    assert sum(owed.values()) == 100
    with pytest.raises(SplitError, match="100%"):
        compute_owed(10000, "percent", [(A, 50), (B, 40)])


def test_shares_split_couple_counts_double():
    owed = compute_owed(15000, "shares", [(A, 1), (B, 1), (C, 2)])
    assert owed == {A: 3750, B: 3750, C: 7500}
    owed = compute_owed(100, "shares", [(A, 1), (B, 1), (C, 1)])
    assert sorted(owed.values()) == [33, 33, 34] and sum(owed.values()) == 100


def test_split_rejects_bad_input():
    with pytest.raises(SplitError):
        compute_owed(100, "equal", [])
    with pytest.raises(SplitError, match="once"):
        compute_owed(100, "equal", [(A, None), (A, None)])
    with pytest.raises(SplitError):
        compute_owed(100, "exact", [(A, None)])
    with pytest.raises(SplitError):
        compute_owed(100, "exact", [(A, -10), (B, 11)])
    with pytest.raises(SplitError):
        compute_owed(100, "shares", [(A, 0), (B, 0)])
    with pytest.raises(SplitError):
        compute_owed(0, "equal", [(A, None)])


def test_multiple_payers():
    assert compute_paid(10000, [(A, 60), (B, 40)]) == {A: 6000, B: 4000}
    with pytest.raises(SplitError, match="Payers paid"):
        compute_paid(10000, [(A, 60)])


def test_build_shares_merges_payers_and_debtors():
    rows = build_shares({A: 30000}, {A: 10000, B: 10000, C: 10000})
    assert rows == [
        {"user_id": A, "paid": 300.0, "owed": 100.0},
        {"user_id": B, "paid": 0.0, "owed": 100.0},
        {"user_id": C, "paid": 0.0, "owed": 100.0},
    ]
    # someone who paid but owes nothing still gets a row; zero/zero rows are dropped
    assert build_shares({A: 100}, {B: 100, C: 0}) == [
        {"user_id": A, "paid": 1.0, "owed": 0.0},
        {"user_id": B, "paid": 0.0, "owed": 1.0},
    ]


def test_net_balances_and_settlements():
    shares = [
        {"user_id": A, "paid": "300.00", "owed": "100.00"},
        {"user_id": B, "paid": "0.00", "owed": "100.00"},
        {"user_id": C, "paid": "0.00", "owed": "100.00"},
    ]
    net = net_balances([A, B, C, D], shares, [])
    assert net == {A: 20000, B: -10000, C: -10000, D: 0}
    net = net_balances([A, B, C, D], shares, [{"from_user": B, "to_user": A, "amount": "100.00"}])
    assert net == {A: 10000, B: 0, C: -10000, D: 0}
    assert sum(net.values()) == 0


def test_simplify_chain_becomes_one_payment():
    # A owes B 20, B owes C 20  ->  A pays C 20
    assert simplify_debts({A: -2000, B: 0, C: 2000}) == [(A, C, 2000)]


def test_simplify_uses_at_most_n_minus_1_payments_and_settles_everyone():
    net = {A: 5000, B: 3000, C: -1000, D: -7000}
    payments = simplify_debts(net)
    assert len(payments) <= len([v for v in net.values() if v]) - 1
    after = dict(net)
    for f, t, amt in payments:
        assert amt > 0
        after[f] += amt
        after[t] -= amt
    assert all(v == 0 for v in after.values())


def test_simplify_nothing_owed():
    assert simplify_debts({A: 0, B: 0}) == []


# ---------- itemized ----------

from app.services.splitting import compute_itemized, pairwise_debts  # noqa: E402


def test_itemized_shares_items_and_spreads_tax_pro_rata():
    # A had a ₹600 pizza, B and C shared a ₹300 salad; ₹100 tax+tip on a ₹1,000 bill
    owed = compute_itemized(100000, [("Pizza", 600, [A]), ("Salad", 300, [B, C])])
    assert owed == {A: 66667, B: 16667, C: 16666}
    assert sum(owed.values()) == 100000


def test_itemized_discount_scales_down():
    owed = compute_itemized(9000, [("x", 50, [A]), ("y", 50, [B])])  # ₹100 of items, ₹90 paid
    assert owed == {A: 4500, B: 4500}


def test_itemized_rejects_bad_items():
    with pytest.raises(SplitError):
        compute_itemized(100, [])
    with pytest.raises(SplitError, match="who had"):
        compute_itemized(100, [("x", 1, [])])
    with pytest.raises(SplitError):
        compute_itemized(100, [("x", 0, [A])])
    with pytest.raises(SplitError, match="once"):
        compute_itemized(100, [("x", 1, [A, A])])


# ---------- simplify off ----------

def _shares(paid_by, owed):
    users = set(paid_by) | set(owed)
    return [{"user_id": u, "paid": paid_by.get(u, 0), "owed": owed.get(u, 0)} for u in users]


def test_pairwise_keeps_debts_with_the_payer():
    # A pays 300 for A,B,C; B pays 90 for B,C
    expenses = [
        _shares({A: 300}, {A: 100, B: 100, C: 100}),
        _shares({B: 90}, {B: 45, C: 45}),
    ]
    assert pairwise_debts(expenses, []) == [(B, A, 10000), (C, A, 10000), (C, B, 4500)]
    # simplified, C would pay A directly instead of paying B at all
    net = net_balances([A, B, C], [s for e in expenses for s in e], [])
    assert len(simplify_debts(net)) == 2


def test_pairwise_nets_each_pair_and_applies_settlements():
    expenses = [_shares({A: 100}, {A: 50, B: 50}), _shares({B: 40}, {A: 20, B: 20})]
    assert pairwise_debts(expenses, []) == [(B, A, 3000)]
    assert pairwise_debts(expenses, [{"from_user": B, "to_user": A, "amount": 30}]) == []
    assert pairwise_debts(expenses, [{"from_user": B, "to_user": A, "amount": 50}]) == [(A, B, 2000)]


def test_pairwise_matches_net_balances_per_person():
    expenses = [
        _shares({A: 120, B: 30}, {A: 50, B: 50, C: 50}),
        _shares({C: 99.99}, {A: 33.33, B: 33.33, C: 33.33}),
        _shares({D: 10}, {A: 10}),
    ]
    settlements = [{"from_user": B, "to_user": A, "amount": 5}]
    net = net_balances([A, B, C, D], [s for e in expenses for s in e], settlements)
    from_pairs = {u: 0 for u in net}
    for f, t, amt in pairwise_debts(expenses, settlements):
        from_pairs[f] -= amt
        from_pairs[t] += amt
    assert from_pairs == net
