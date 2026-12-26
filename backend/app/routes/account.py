"""The signed-in user's own things: display name, group invitations, notifications."""
from __future__ import annotations

from fastapi import APIRouter, Depends

from app.auth.dependencies import CurrentUser, get_current_user, user_scoped_client
from app.models.schemas import ProfileIn
from app.routes.groups import _group_detail, rpc

router = APIRouter(tags=["account"])


@router.get("/me")
async def get_me(user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    rows = client.table("profiles").select("full_name").eq("id", user.id).execute().data
    return {"id": user.id, "email": user.email, "full_name": (rows[0]["full_name"] if rows else None)}


@router.patch("/me")
async def update_me(body: ProfileIn, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    name = " ".join(body.full_name.split())  # trim and collapse spaces
    client.table("profiles").update({"full_name": name}).eq("id", user.id).execute()
    return {"id": user.id, "email": user.email, "full_name": name}


@router.get("/invites")
async def my_invites(user: CurrentUser = Depends(get_current_user)):
    return rpc(user_scoped_client(user), "my_invites")


@router.post("/invites/{invite_id}/accept")
async def accept_invite(invite_id: str, user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    group_id = rpc(client, "respond_to_invite", {"p_invite_id": invite_id, "p_accept": True})
    return _group_detail(client, user, group_id)


@router.post("/invites/{invite_id}/decline")
async def decline_invite(invite_id: str, user: CurrentUser = Depends(get_current_user)):
    rpc(user_scoped_client(user), "respond_to_invite", {"p_invite_id": invite_id, "p_accept": False})
    return {"declined": invite_id}


@router.get("/notifications")
async def notifications(user: CurrentUser = Depends(get_current_user)):
    client = user_scoped_client(user)
    items = (
        client.table("notifications")
        .select("id, group_id, message, created_at, read_at")
        .eq("user_id", user.id).order("created_at", desc=True).limit(50)
        .execute().data
    )
    unread = (
        client.table("notifications").select("id", count="exact", head=True)
        .eq("user_id", user.id).is_("read_at", "null").execute().count
    )
    return {"unread": unread or 0, "items": items}


@router.post("/notifications/read")
async def mark_read(user: CurrentUser = Depends(get_current_user)):
    rpc(user_scoped_client(user), "mark_notifications_read")
    return {"unread": 0}
