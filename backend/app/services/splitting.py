"""Splitwise-style money maths, in whole paise (integers) to avoid float drift.

- compute_owed: how much each participant owes for one expense
- compute_paid: how much each payer put in
- net_balances: per-member balance across expenses and settlements
- simplify_debts: fewest-ish payments that settle a group
"""
from __future__ import annotations

from collections.abc import Iterable, Mapping, Sequence
from decimal import Decimal, InvalidOperation

SPLIT_TYPES = ("equal", "exact", "percent", "shares")


class SplitError(ValueError):
    """The requested split doesn't add up; the message is shown to the user."""


def to_paise(value: float | int | str | Decimal) -> int:
    try:
        d = Decimal(str(value))
    except InvalidOperation as e:
        raise SplitError(f"Not a valid amount: {value}") from e
    p = d * 100
    if p != p.to_integral_value():
        raise SplitError(f"Amounts can have at most 2 decimal places (got {value})")
    return int(p)


def rupees(paise: int) -> float:
    """Paise -> rupees as a float with an exact 2-decimal repr (e.g. 3333 -> 33.33)."""
    return paise / 100


def fmt(paise: int) -> str:
    return f"₹{paise / 100:,.2f}"


def _largest_remainder(total: int, weights: Sequence[Decimal]) -> list[int]:
    """Split total paise in proportion to weights so the parts sum exactly to total.
    Leftover paise go to the largest fractional parts; ties go to the earlier entry."""
    weight_sum = sum(weights)
    raw = [Decimal(total) * w / weight_sum for w in weights]
    parts = [int(r) for r in raw]  # floor, weights are non-negative
    leftover = total - sum(parts)
    order = sorted(range(len(raw)), key=lambda i: (-(raw[i] - parts[i]), i))
    for i in order[:leftover]:
        parts[i] += 1
    return parts


def compute_owed(
    total: int,
    split_type: str,
    participants: Sequence[tuple[str, float | int | str | None]],
) -> dict[str, int]:
    """participants: (user_id, value). value is ignored for 'equal', is rupees for
    'exact', a percentage for 'percent', and a share count for 'shares'."""
    if total <= 0:
        raise SplitError("Amount must be more than zero")
    if not participants:
        raise SplitError("Choose at least one person to split with")
    ids = [uid for uid, _ in participants]
    if len(set(ids)) != len(ids):
        raise SplitError("Each person can only appear once in a split")

    if split_type == "equal":
        base, extra = divmod(total, len(ids))
        return {uid: base + (1 if i < extra else 0) for i, uid in enumerate(ids)}

    values: list[Decimal] = []
    for uid, v in participants:
        if v is None:
            raise SplitError(f"Enter a value for everyone in a {split_type} split")
        try:
            d = Decimal(str(v))
        except InvalidOperation as e:
            raise SplitError(f"Not a valid number: {v}") from e
        if d < 0:
            raise SplitError("Values can't be negative")
        values.append(d)

    if split_type == "exact":
        owed = [to_paise(v) for v in values]
        if sum(owed) != total:
            raise SplitError(f"Amounts add up to {fmt(sum(owed))}, not {fmt(total)}")
        return dict(zip(ids, owed))

    if split_type == "percent":
        if sum(values) != 100:
            raise SplitError(f"Percentages add up to {sum(values)}%, not 100%")
        return dict(zip(ids, _largest_remainder(total, values)))

    if split_type == "shares":
        if sum(values) <= 0:
            raise SplitError("Give at least one person a share")
        return dict(zip(ids, _largest_remainder(total, values)))

    raise SplitError(f"Unknown split type: {split_type}")


def compute_itemized(
    total: int,
    items: Sequence[tuple[str, float | int | str, Sequence[str]]],
) -> dict[str, int]:
    """Receipt split by item: items are (name, rupees, user_ids). Each item is
    shared equally by the people who had it. Whatever the items don't cover
    (tax, tip, service charge, or a discount) is shared in proportion to what
    each person had, so the shares always add up to the receipt total."""
    if total <= 0:
        raise SplitError("Amount must be more than zero")
    if not items:
        raise SplitError("Add at least one item")
    weights: dict[str, Decimal] = {}
    for name, amount, user_ids in items:
        paise = to_paise(amount)
        if paise <= 0:
            raise SplitError(f"“{name}” needs an amount more than zero")
        if not user_ids:
            raise SplitError(f"Choose who had “{name}”")
        if len(set(user_ids)) != len(user_ids):
            raise SplitError(f"Each person can only be on “{name}” once")
        for uid in user_ids:
            weights[uid] = weights.get(uid, Decimal(0)) + Decimal(paise) / len(user_ids)
    ids = list(weights)
    return dict(zip(ids, _largest_remainder(total, [weights[u] for u in ids])))


def compute_paid(total: int, payers: Sequence[tuple[str, float | int | str]]) -> dict[str, int]:
    if not payers:
        raise SplitError("Someone has to have paid")
    paid: dict[str, int] = {}
    for uid, amount in payers:
        if uid in paid:
            raise SplitError("Each payer can only appear once")
        p = to_paise(amount)
        if p < 0:
            raise SplitError("Paid amounts can't be negative")
        paid[uid] = p
    if sum(paid.values()) != total:
        raise SplitError(f"Payers paid {fmt(sum(paid.values()))}, not {fmt(total)}")
    return paid


def build_shares(paid: Mapping[str, int], owed: Mapping[str, int]) -> list[dict]:
    """Merge payer and debtor maps into rows for expense_shares (rupees)."""
    rows = []
    for uid in dict.fromkeys([*paid, *owed]):  # stable, de-duplicated order
        p, o = paid.get(uid, 0), owed.get(uid, 0)
        if p or o:
            rows.append({"user_id": uid, "paid": rupees(p), "owed": rupees(o)})
    return rows


def net_balances(
    member_ids: Iterable[str],
    shares: Iterable[Mapping],
    settlements: Iterable[Mapping],
) -> dict[str, int]:
    """Positive = the group owes this member; negative = they owe the group.
    shares: rows with user_id/paid/owed; settlements: from_user/to_user/amount."""
    net = {uid: 0 for uid in member_ids}
    for s in shares:
        net[s["user_id"]] = net.get(s["user_id"], 0) + to_paise(s["paid"]) - to_paise(s["owed"])
    for t in settlements:
        amount = to_paise(t["amount"])
        net[t["from_user"]] = net.get(t["from_user"], 0) + amount
        net[t["to_user"]] = net.get(t["to_user"], 0) - amount
    return net


def simplify_debts(net: Mapping[str, int]) -> list[tuple[str, str, int]]:
    """Greedy: the biggest debtor pays the biggest creditor until everyone is even.
    Each payment clears at least one person, so it uses at most n-1 payments.
    (The true minimum is NP-hard; this is the standard practical heuristic.)
    Returns (from_user, to_user, paise), deterministic for equal amounts."""
    creditors = sorted(((v, u) for u, v in net.items() if v > 0), key=lambda x: (-x[0], x[1]))
    debtors = sorted(((-v, u) for u, v in net.items() if v < 0), key=lambda x: (-x[0], x[1]))
    payments: list[tuple[str, str, int]] = []
    while creditors and debtors:
        credit, to_user = creditors.pop(0)
        debt, from_user = debtors.pop(0)
        amount = min(credit, debt)
        payments.append((from_user, to_user, amount))
        if credit > amount:
            creditors.append((credit - amount, to_user))
            creditors.sort(key=lambda x: (-x[0], x[1]))
        if debt > amount:
            debtors.append((debt - amount, from_user))
            debtors.sort(key=lambda x: (-x[0], x[1]))
    return payments


def pairwise_debts(
    expenses: Iterable[Iterable[Mapping]],
    settlements: Iterable[Mapping],
) -> list[tuple[str, str, int]]:
    """Who owes whom when "simplify debts" is off: debts stay between the people
    who actually shared an expense. Within one expense, each person who owes
    pays the people who paid (for the usual single payer: everyone owes the
    payer their share). Settlements reduce the debt between the two people.
    Then each pair is netted, so A and B never owe each other both ways.
    Per person, the result adds up to exactly their net balance."""
    owe: dict[tuple[str, str], int] = {}
    for shares in expenses:
        net = {s["user_id"]: to_paise(s["paid"]) - to_paise(s["owed"]) for s in shares}
        for frm, to, amount in simplify_debts(net):
            owe[(frm, to)] = owe.get((frm, to), 0) + amount
    for t in settlements:
        key = (t["from_user"], t["to_user"])
        owe[key] = owe.get(key, 0) - to_paise(t["amount"])

    payments: list[tuple[str, str, int]] = []
    for a, b in sorted({tuple(sorted(k)) for k in owe}):
        diff = owe.get((a, b), 0) - owe.get((b, a), 0)
        if diff > 0:
            payments.append((a, b, diff))
        elif diff < 0:
            payments.append((b, a, -diff))
    return sorted(payments, key=lambda p: (-p[2], p[0], p[1]))
