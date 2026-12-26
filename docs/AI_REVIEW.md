# Receipt checks: what was built, what broke, and how it was caught

<table>
  <tr>
    <td align="center"><img src="screenshots/08-total-mismatch.png" width="240" alt="Dialog warning that the items don't match the total"><br><sub>Items don't add up: warned before saving</sub></td>
    <td align="center"><img src="screenshots/09-new-user-flag.png" width="240" alt="A ₹1,00,000 receipt flagged as unusually high"><br><sub>New user, ₹1,00,000 receipt: flagged</sub></td>
  </tr>
</table>

## 1. Items that don't add up to the total

The app checks **items + tax − discount** against the printed total. The maths is done in paise, and gaps of up to ₹1 are allowed for round-off. Tax, GST, service charge and discount lines are kept separate from the items.

| Receipt (real Groq scan) | Items | Tax | Discount | Total | Result |
|---|---|---|---|---|---|
| Toit, happy-hour discount + GST | ₹1,200 | ₹54 | ₹120 | ₹1,134 | ✅ no warning |
| Toit, one item missing | ₹1,200 | ₹60 | – | ₹1,560 | ⚠️ "₹300 isn't accounted for" |

When the totals don't match, a banner shows on the result. **Add to expenses** and **Split in a group** first open a confirm dialog with the breakdown, offering *Go back* or *Save anyway*.

> The scan itself still stores a receipt record when it runs. The check runs before the **expense** is saved.

## 2. A new user scans a ₹1,00,000 receipt

A user with no spending history has no averages to compare against. In that case the check falls back to a fixed limit of ₹20,000, which you can change with `ANOMALY_ABSOLUTE_THRESHOLD`. It applies to each item and to the receipt total. Results:
- **₹1,00,000 receipt** (printed with "Rs." or "₹"): flagged.
- **₹1,00,000 split across five items of ~₹20,000 each:** flagged, because the total is checked too.
- **₹450 lunch:** not flagged.

Testing turned up two inputs that got past the check. Both are now fixed and have regression tests:

| Model returned | Before | After |
|---|---|---|
| `currency: "Rs."` / `"₹"` | not INR, so the limit was skipped and **not flagged** | normalized to `INR`, **flagged** |
| amount `"Rs.450"` | parsed as **0.45** | 450 |
| amount `"Rs. 1,00,000.00"` | parsed as **nothing** (total lost) | 100000 |

## 3. What AI wrote, one mistake, and how it was found

**What AI wrote.** Claude, an AI coding assistant, wrote most of SmartSpend's newer code:
- the Splitwise-style groups: tables, security rules, the code that works out who owes whom, and the Android screens
- the anomaly check, including the ₹20,000 fallback for users with no history
- the tests and the README

I reviewed the work, ran it on an emulator and decided what to ship.

**One mistake it made.** To flag big receipts from new users, Claude added a ₹20,000 limit that applies only when `currency == "INR"`. It tested this with receipt objects built by hand with `currency="INR"`, so the tests skipped the step that reads the model's reply. They checked the rule but not the real input. The prompt asks the model for a 3-letter code, but nothing enforces it, and Indian receipts print "Rs." everywhere. If the model copied "Rs." into the currency field, a new user's ₹1,00,000 receipt was not flagged, which is exactly the case the fix was for.

**How I found it.** I stopped asking "does it work?" and asked "what does it depend on?" The limit depends on one text field the model fills in, and feeding it "Rs", "Rs." and "₹" showed that all three got through. Running the whole pipeline with a faked model reply in "Rs." amounts then showed the flag's reason was missing the receipt total. That led to a second bug: `"Rs.450"` was being read as 0.45.

**Lesson:** test the code that reads the model's output with the messy text the model actually writes, not with clean objects built by hand.

<sub>Tests: `cd backend && uv run pytest` (50 passing) · `cd Android && ./gradlew testDebugUnitTest`</sub>
