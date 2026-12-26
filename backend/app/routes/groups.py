"""Shared groups, Splitwise-style.

Reads go through RLS-scoped table selects (plus the group_people function for
names). Every write is a Postgres function (see supabase/migrations/) that
checks membership and that the shares balance. The backend's job is the money
maths: turning a split into exact per-person shares, and computing balances
and who should pay whom.
"""
from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException
from postgrest.exceptions import APIError

from app.auth.dependencies import CurrentUser, get_current_user, user_scoped_client
from app.models.schemas import GroupExpenseIn, GroupIn, GroupMemberIn, SettlementIn, SimplifyIn
from app.services.splitting import (
    SplitError,
    build_shares,
    compute_itemized,
    compute_owed,
    compute_paid,
    net_balances,
    pairwise_debts,
    rupees,
    simplify_debts,
    to_paise,
)

router = APIRouter(prefix="/groups", tags=["groups"])

# Postgres error codes raised by the migrations' functions -> HTTP status
_STATUS = {"42501": 404, "P0002": 404, "22023": 400, "23505": 409, "23514": 400}


def rpc(client, fn: str, params: dict | None = None):
    try:
        return client.rpc(fn, params or {}).execute().data
    except APIError as e:
        raise HTTPException(status_code=_STATUS.get(e.code or "", 400), detail=e.message or str(e))


def _payments(group: dict, member_ids: list[str], expenses: list[dict], settlements: list[dict]):
    if group.get("simplify_debts", True):
        net = net_balances(member_ids, [s for e in expenses for s in e["expense_shares"]], settlements)
        return simplify_debts(net)
    return pairwise_debts([e["expense_shares"] for e in expenses], settlements)


def _load(client, group_id: str):
    groups = (
        client.table("groups").select("id, name, created_at, simplify_debts")
        .eq("id", group_id).execute().data
    )
    if not groups:
        raise HTTPException(status_code=404, detail="Group not found")
    people = rpc(client, "group_people", {"p_group_id": group_id})
    expenses = (
        client.table("group_expenses")
        .select("id, title, amount, category, split_type, split_input, expense_date, receipt_id, "
                "created_by, created_at, updated_at, expense_shares(user_id, paid, owed)")
        .eq("group_id", group_id)
        .order("expense_date", desc=True).order("created_at", desc=True)
        .execute().data
    )
    settlements = (
        client.table("settlements")
        .select("id, from_user, to_user, amount, created_by, created_at")
        .eq("group_id", group_id).order("created_at", desc=True)
        .execute().data
    )
    invites = (
        client.table("group_invites").select("id, email, created_at")
        .eq("group_id", group_id).order("created_at").execute().data
    )
    return groups[0], people, expenses, settlements, invites


def _group_detail(client, user: CurrentUser, group_id: str) -> dict:
    group, people, expenses, settlements, invites = _load(client, group_id)
    member_ids = [p["user_id"] for p in people if p["is_member"]]
    net = net_balances(
        [p["user_id"] for p in people],
        [s for e in expenses for s in e["expense_shares"]],
        settlements,
    )
    return {
        "id": group["id"],
        "name": group["name"],
        "created_at": group["created_at"],
        "simplify_debts": group["simplify_debts"],
        "me": user.id,
        "members": [
            {"user_id": p["user_id"], "name": p["name"], "email": p["email"],
             "balance": rupees(net.get(p["user_id"], 0))}
            for p in people if p["is_member"]
        ],
        # people who left but still appear in older expenses
        "former_members": [
            {"user_id": p["user_id"], "name": p["name"]} for p in people if not p["is_member"]
        ],
        "invites": invites,
        "expenses": [
            {
                **{k: e[k] for k in ("id", "title", "amount", "category", "split_type", "split_input",
                                     "expense_date", "receipt_id", "created_by", "created_at", "updated_at")},
                "shares": e["expense_shares"],
                "editable": all(s["user_id"] in member_ids for s in e["expense_shares"]),
            }
            for e in expenses
        ],
        "settlements": settlements,
        "suggested_payments": [
            {"from_user": f, "to_user": t, "amount": rupees(p)}
            for f, t, p in _payments(group, member_ids, expenses, settlements)
        ],
    }


def _shares_for(body: GroupExpenseIn, user: CurrentUser) -> tuple[int, list[dict], dict]:
    """(total paise, expense_shares rows, split_input to store for editing)."""
    try:
        total = to_paise(body.amount)
        if body.split_type == "itemized":
            items = body.items or []
            owed = compute_itemized(total, [(i.name, i.amount, [str(u) for u in i.user_ids]) for i in items])
            split_input = {"items": [
                {"name": i.name, "amount": i.amount, "user_ids": [str(u) for u in i.user_ids]} for i in items
            ]}
        else:
            entries = [(str(p.user_id), p.value) for p in body.split_with]
            owed = compute_owed(total, body.split_type, entries)
            split_input = {"split_with": [{"user_id": u, "value": v} for u, v in entries]}
        payers = [(str(p.user_id), p.amount) for p in body.paid_by or []] or [(user.id, body.amount)]
        paid = compute_paid(total, payers)
    except SplitError as e:
        raise HTTPException(status_code=400, detail=str(e))
    split_input["paid_by"] = [{"user_id": u, "amount": rupees(p)} for u, p in paid.items()]
    return total, build_shares(paid, owed), split_input


@router.get("")
async def list_groups(user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    rows = (
        client.table("group_members").select("groups(id, name, created_at)")
        .eq("user_id", user.id).execute().data
    )
    groups = [r["groups"] for r in rows if r.get("groups")]
    if not groups:
        return []
    gids = [g["id"] for g in groups]

    counts: dict[str, int] = {}
    for m in client.table("group_members").select("group_id").in_("group_id", gids).execute().data:
        counts[m["group_id"]] = counts.get(m["group_id"], 0) + 1

    # my balance per group = what I paid - what I owe + what I sent - what I received
    balance = {gid: 0 for gid in gids}
    for s in (client.table("expense_shares").select("paid, owed, group_expenses(group_id)")
              .eq("user_id", user.id).execute().data):
        gid = (s.get("group_expenses") or {}).get("group_id")
        if gid in balance:
            balance[gid] += to_paise(s["paid"]) - to_paise(s["owed"])
    for t in (client.table("settlements").select("group_id, from_user, to_user, amount")
              .or_(f"from_user.eq.{user.id},to_user.eq.{user.id}").execute().data):
        if t["group_id"] in balance:
            balance[t["group_id"]] += (1 if t["from_user"] == user.id else -1) * to_paise(t["amount"])

    groups.sort(key=lambda g: g["created_at"], reverse=True)
    return [
        {"id": g["id"], "name": g["name"], "created_at": g["created_at"],
         "member_count": counts.get(g["id"], 0), "my_balance": rupees(balance[g["id"]])}
        for g in groups
    ]


@router.post("")
async def create_group(body: GroupIn, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    emails = [e.strip() for e in body.member_emails if e.strip()]
    group_id = rpc(client, "create_group", {"p_name": body.name.strip(), "p_member_emails": emails})
    return _group_detail(client, user, group_id)


@router.get("/{group_id}")
async def get_group(group_id: str, user: CurrentUser = Depends(get_current_user)):
    return _group_detail(user_scoped_client(user), user, group_id)


@router.patch("/{group_id}/simplify")
async def set_simplify(group_id: str, body: SimplifyIn, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    rpc(client, "set_group_simplify", {"p_group_id": group_id, "p_enabled": body.enabled})
    return _group_detail(client, user, group_id)


# ---------- people ----------

@router.post("/{group_id}/invites")
async def invite(group_id: str, body: GroupMemberIn, user: CurrentUser = Depends(get_current_user)):
    """Always creates a pending invite, whether or not the email has an account."""
    client = user_scoped_client(user)
    rpc(client, "invite_to_group", {"p_group_id": group_id, "p_email": body.email.strip()})
    return _group_detail(client, user, group_id)


@router.delete("/{group_id}/invites/{invite_id}")
async def cancel_invite(group_id: str, invite_id: str, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    rpc(client, "cancel_invite", {"p_invite_id": invite_id})
    return _group_detail(client, user, group_id)


@router.delete("/{group_id}/members/{user_id}")
async def remove_member(group_id: str, user_id: str, user: CurrentUser = Depends(get_current_user)):
    """Leave (your own id) or remove someone. Returns null if you left."""
    client = user_scoped_client(user)
    group, people, expenses, settlements, _ = _load(client, group_id)
    if not group["simplify_debts"]:
        # with simplify off, a zero net balance can still hide debts in both
        # directions (A owes B, C owes A); those must be settled first
        member_ids = [p["user_id"] for p in people if p["is_member"]]
        if any(user_id in (f, t) for f, t, _ in _payments(group, member_ids, expenses, settlements)):
            if user_id == user.id:
                detail = "You still have debts to settle in this group. Settle up first."
            else:
                name = next((p["name"] for p in people if p["user_id"] == user_id), "They")
                detail = f"{name} still has debts to settle in this group. Settle up first."
            raise HTTPException(status_code=400, detail=detail)
    rpc(client, "remove_group_member", {"p_group_id": group_id, "p_user_id": user_id})
    if user_id == user.id:
        return None
    return _group_detail(client, user, group_id)


# ---------- expenses ----------

@router.post("/{group_id}/expenses")
async def add_expense(group_id: str, body: GroupExpenseIn, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    total, shares, split_input = _shares_for(body, user)
    rpc(client, "create_group_expense", {
        "p_group_id": group_id,
        "p_title": body.title.strip(),
        "p_amount": rupees(total),
        "p_category": body.category,
        "p_split_type": body.split_type,
        "p_shares": shares,
        "p_split_input": split_input,
        "p_expense_date": str(body.expense_date) if body.expense_date else None,
        "p_receipt_id": str(body.receipt_id) if body.receipt_id else None,
    })
    return _group_detail(client, user, group_id)


@router.put("/{group_id}/expenses/{expense_id}")
async def edit_expense(group_id: str, expense_id: str, body: GroupExpenseIn,
                       user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    total, shares, split_input = _shares_for(body, user)
    rpc(client, "update_group_expense", {
        "p_expense_id": expense_id,
        "p_title": body.title.strip(),
        "p_amount": rupees(total),
        "p_category": body.category,
        "p_split_type": body.split_type,
        "p_shares": shares,
        "p_split_input": split_input,
        "p_expense_date": str(body.expense_date) if body.expense_date else None,
    })
    return _group_detail(client, user, group_id)


@router.delete("/{group_id}/expenses/{expense_id}")
async def delete_expense(group_id: str, expense_id: str, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    rpc(client, "delete_group_expense", {"p_expense_id": expense_id})
    return _group_detail(client, user, group_id)


@router.post("/{group_id}/settlements")
async def settle_up(group_id: str, body: SettlementIn, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    from_user = str(body.from_user_id) if body.from_user_id else user.id
    try:
        amount = to_paise(body.amount)
    except SplitError as e:
        raise HTTPException(status_code=400, detail=str(e))
    rpc(client, "record_settlement", {
        "p_group_id": group_id,
        "p_from_user": from_user,
        "p_to_user": str(body.to_user_id),
        "p_amount": rupees(amount),
    })
    return _group_detail(client, user, group_id)
