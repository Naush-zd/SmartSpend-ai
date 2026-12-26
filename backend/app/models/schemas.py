from datetime import date
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, Field, model_validator


class LineItem(BaseModel):
    name: str
    amount: float
    category: str | None = None


class ExtractedReceipt(BaseModel):
    merchant_name: str | None = None
    receipt_date: date | None = None
    total_amount: float | None = None
    currency: str = "INR"
    items: list[LineItem] = Field(default_factory=list)
    # tax + service charge + tip, and discounts (positive number), so that
    # sum(items) + tax_amount - discount_amount should equal total_amount
    tax_amount: float | None = None
    discount_amount: float | None = None


class ScanResult(ExtractedReceipt):
    is_anomaly: bool = False
    anomaly_reason: str | None = None
    receipt_id: str | None = None


# --- request bodies ---

class ExpenseIn(BaseModel):
    title: str
    amount: float
    category: str
    note: str | None = None
    expense_date: date | None = None


class SplitMemberIn(BaseModel):
    name: str
    amount_owed: float


class SplitIn(BaseModel):
    title: str
    total_amount: float
    receipt_id: str | None = None
    members: list[SplitMemberIn]


# --- groups (Splitwise-style) ---

class GroupIn(BaseModel):
    name: str = Field(min_length=1, max_length=80)
    member_emails: list[str] = Field(default_factory=list)


class GroupMemberIn(BaseModel):
    email: str = Field(min_length=3, max_length=254)


class SplitEntry(BaseModel):
    user_id: UUID
    # ignored for "equal"; rupees for "exact"; % for "percent"; count for "shares"
    value: float | None = None


class ItemEntry(BaseModel):
    """One receipt line in an itemized split, shared by the people who had it."""
    name: str = Field(min_length=1, max_length=120)
    amount: float = Field(gt=0)
    user_ids: list[UUID] = Field(min_length=1)


class PayerEntry(BaseModel):
    user_id: UUID
    amount: float


class GroupExpenseIn(BaseModel):
    title: str = Field(min_length=1, max_length=120)
    amount: float = Field(gt=0)
    category: str = "Other"
    split_type: Literal["equal", "exact", "percent", "shares", "itemized"] = "equal"
    # who's in the split, for every type except "itemized"
    split_with: list[SplitEntry] = Field(default_factory=list)
    # receipt lines, for "itemized"; tax/tip = amount - sum(items), shared pro rata
    items: list[ItemEntry] | None = None
    # who paid and how much; defaults to the caller paying the whole amount
    paid_by: list[PayerEntry] | None = None
    expense_date: date | None = None
    receipt_id: UUID | None = None

    @model_validator(mode="after")
    def _split_matches_type(self):
        if self.split_type == "itemized":
            if not self.items:
                raise ValueError("An itemized split needs at least one item")
        elif not self.split_with:
            raise ValueError("Choose at least one person to split with")
        return self


class SimplifyIn(BaseModel):
    enabled: bool


class ProfileIn(BaseModel):
    full_name: str = Field(min_length=1, max_length=60)


class SettlementIn(BaseModel):
    # defaults to the caller ("I paid them")
    from_user_id: UUID | None = None
    to_user_id: UUID
    amount: float = Field(gt=0)
