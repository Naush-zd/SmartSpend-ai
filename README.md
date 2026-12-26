<div align="center">

# 🧾 SmartSpend AI

**Snap a receipt. AI does the rest. Split it with friends, Splitwise-style.**

A native Android expense tracker. A vision LLM reads your receipts, categorizes every line item and flags unusual spending. Shared groups then split the bill however you like.

![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![FastAPI](https://img.shields.io/badge/FastAPI-backend-009688?logo=fastapi&logoColor=white)
![LangGraph](https://img.shields.io/badge/LangGraph-pipeline-1C3C3C?logo=langchain&logoColor=white)
![Groq](https://img.shields.io/badge/Groq-vision%20LLM-F55036)
![Supabase](https://img.shields.io/badge/Supabase-Auth%20%7C%20Postgres%20%7C%20Storage-3FCF8E?logo=supabase&logoColor=white)

</div>

---

## 📸 Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/01-scan.png" width="230" alt="Receipt preview before scanning"><br><sub><b>Pick a receipt</b></sub></td>
    <td align="center"><img src="docs/screenshots/02-anomaly.png" width="230" alt="AI-extracted items with a high-spend warning"><br><sub><b>AI extraction + anomaly flag</b></sub></td>
    <td align="center"><img src="docs/screenshots/03-result.png" width="230" alt="Categorized items with add and split actions"><br><sub><b>Add to expenses or split it</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/04-groups.png" width="230" alt="Groups list with notification badge"><br><sub><b>Your groups + notifications</b></sub></td>
    <td align="center"><img src="docs/screenshots/05-group-detail.png" width="230" alt="Group balances and simplify-debts toggle"><br><sub><b>Balances, settle up, simplify debts</b></sub></td>
    <td align="center"><img src="docs/screenshots/07-add-expense.png" width="230" alt="Add expense dialog with split types"><br><sub><b>Split equally, exact, %, or shares</b></sub></td>
  </tr>
</table>

## 🎬 Demo

Full walkthrough (2:42): scanning a receipt, the total-mismatch warning, adding expenses, splitting a group bill by percent, settling up, and the high-spend flag.

<p align="center">
  <a href="https://cdn.jsdelivr.net/gh/Naush-zd/SmartSpend-ai@main/docs/walkthrough.mp4">
    <img src="docs/walkthrough-poster.jpg" width="300" alt="Play the SmartSpend walkthrough video">
  </a>
  <br><sub>▶️ Click to play in your browser (<a href="docs/walkthrough.mp4">download MP4</a>)</sub>
</p>

<details>
<summary>Earlier demo (sign up, scan, split, settle)</summary>

https://github.com/Naush-zd/SmartSpend-ai/raw/main/docs/demo.mp4

</details>

**Try it:** [download the debug APK](releases/smartspend-debug.apk) (Android 8.0+). It talks to the hosted backend on Render, so you don't need any local setup. *(This build predates shared groups. To try those, build from source.)*

---

## ✨ Features

### 🤖 AI receipt scanning
- Take a photo or pick one from the gallery. A **Groq vision LLM** extracts the merchant, date, total, tax, discount and every line item.
- Each item is **auto-categorized**, for example Food & Dining, Groceries or Shopping.
- **Anomaly detection** flags items over 2× your average for that category. For new users with no history yet, it falls back to an absolute ₹20,000 threshold (configurable), so a ₹1,00,000 receipt never slips through unnoticed.

- **Total check:** if the items, tax and discounts don't add up to the printed total, you're warned before the expense is saved.

> 📝 How these checks were tested, plus a bug the testing caught: [docs/AI_REVIEW.md](docs/AI_REVIEW.md)

### 👥 Shared groups (Splitwise-style)
- **Real accounts:** invite people by email. They accept in their own app, and anyone who doesn't have an account yet gets the invite when they sign up.
- **Five ways to split:** equally, exact amounts, percentages, shares, or **item by item from a scanned receipt**. With itemized splits, tax and discount are shared in proportion.
- **Balances that add up:** all maths is done in integer paise with largest-remainder rounding, so there are no lost paisa.
- **Simplify debts:** turn it on for the fewest possible payments, or off to keep debts between the people who actually shared each bill.
- **Settle up**, **edit or delete expenses**, and **leave or remove members**, but only once they're settled.

### 🔔 Notifications
- An in-app inbox for group activity: new expenses, payments, invites, and people joining or leaving.

### 📒 Expense tracking
- Add one manually or add a scanned receipt in one tap. Browse by category and swipe to delete.

---

## 🏗️ Architecture

```
┌──────────────────────────────────────┐
│  Android app                         │
│  Kotlin · Jetpack Compose · MVVM     │
└───────┬───────────────────┬──────────┘
        │ auth + expenses   │ scan · groups · notifications
        ▼                   ▼
┌───────────────┐   ┌──────────────────────────────┐
│   Supabase    │◄──│  FastAPI backend             │
│ Auth·Postgres │   │  LangGraph + Groq (scan)     │
│ Storage · RLS │   │  splitting engine (groups)   │
└───────────────┘   └──────────────────────────────┘
```

- **Direct to Supabase:** auth and personal expenses. Row-level security keeps each user's data isolated.
- **Through the backend:**
  - **Receipt scan.** The Groq key and the LangGraph pipeline must stay off the device.
  - **Groups.** The backend computes balances and debt simplification, then writes through `SECURITY DEFINER` Postgres functions that validate membership and share totals.
- **Same identity for every call:** the backend uses the caller's own Supabase JWT, so RLS still applies.

### Scan pipeline (LangGraph)

```
image ─► vision extract   (merchant, date, total, tax, discount, items)
      ─► categorize       (per line item)
      ─► anomaly check    (> 2× category average, or above the absolute limit for new users)
      ─► persist          (receipt + line items + image in Storage)
```

### Group security model
- Members can **read** group data through RLS select policies. All **writes** go through RPC functions in a locked-down `private` schema with `search_path = ''`.
- Invites match only **verified** emails from `auth.users`. Profiles are locked so users can edit only their display name, which prevents email spoofing and enumeration.

---

## 🧰 Tech stack

| Layer | Tech |
|---|---|
| Android | Kotlin, Jetpack Compose (Material 3), MVVM, Navigation, Coil |
| Auth / DB / Storage | Supabase: supabase-kt on Android, supabase-py on the backend |
| Backend | FastAPI, LangGraph, Groq (vision + text LLMs) |
| Networking | Retrofit + kotlinx-serialization (app → backend), Ktor (supabase-kt) |
| Tooling | uv (Python), Gradle (AGP 9, Kotlin 2.4), pytest |

## 📁 Project layout

```
Android/              native Android app (Kotlin, Compose)
backend/              FastAPI + LangGraph service
  app/chains/         receipt pipeline
  app/routes/         scan, groups, account endpoints
  app/services/       splitting engine, receipt totals
  tests/              pytest suite
supabase/
  schema.sql          base schema + RLS
  migrations/         groups, invites, notifications, tax/discount
docs/                 screenshots and demo video
```

---

## 🚀 Setup

### Prerequisites
- A Supabase project. In the SQL editor, run `supabase/schema.sql`, then each file in `supabase/migrations/` in order:
  1. `20261226_groups.sql`
  2. `20261227_groups_part2.sql`
  3. `20261228_receipt_tax_discount.sql`
- A Groq API key, free at [console.groq.com](https://console.groq.com).
- Python 3.12 + [uv](https://docs.astral.sh/uv/), Android Studio, and an emulator or device.

### Backend

```bash
cd backend
cp .env.example .env      # fill in SUPABASE_URL, SUPABASE_KEY, GROQ_API_KEY
uv sync
uv run uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Optional: set `ANOMALY_ABSOLUTE_THRESHOLD` (default `20000`) to change the new-user spending limit.

### Android

Add your keys to `Android/local.properties`, which is gitignored:

```properties
SUPABASE_URL=https://<project>.supabase.co
SUPABASE_ANON_KEY=<publishable key>
BACKEND_BASE_URL=http://10.0.2.2:8000/
```

Build and run from Android Studio, or with `./gradlew installDebug`.

> On Android 17+ the app declares `ACCESS_LOCAL_NETWORK` so the emulator can reach `10.0.2.2`. Alternatively, run `adb reverse tcp:8000 tcp:8000` and use `http://localhost:8000/`.

### Tests

```bash
cd backend && uv run pytest
```

---

## ✅ Status

- [x] AI receipt scan with categorization and anomaly detection
- [x] Expense tracking
- [x] Shared groups: invites, five split types, balances, simplify debts, settle up
- [x] Edit and delete expenses; leave and remove members
- [x] In-app notifications
- [ ] Analytics charts
- [ ] Push notifications
- [ ] Instrumented UI tests
