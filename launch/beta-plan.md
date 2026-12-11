# IntentKey beta plan: 90 days to a paid launch

**Goal:** prove that people keep typing with IntentKey and that the connected flow
(*write → task → reminder → follow-up*) is worth paying for, before spending on growth.

Everything below is measured on the operator dashboard at `/admin/metrics` on the IntentKey
service (key: `METRICS_ADMIN_KEY` in `backend/.env`). Numbers there come only from testers who
turn on **Share anonymous usage counts**, plus server-side counts of AI calls. They never include text.

---

## 1. What we measure

| Metric | Definition (as computed on the dashboard) | Target |
|---|---|---|
| Onboarding completion | Reporting installs whose furthest setup step is `done` | **70%+** |
| Keyboard selected | Reporting installs with IntentKey as the current keyboard | watch |
| First useful AI action | Installs with at least one successful AI action (server count) | watch |
| D1 / D7 / D28 retention | Of installs at least N days old, the share that **typed with the keyboard** on day N. App opens don't count | D7 **25%+**, D28 **15%+** |
| Weekly keyboard users | Installs with typing sessions in the last 7 days | grow week over week |
| AI actions per active user | Last 7 days | watch |
| AI success rate | Successful AI calls ÷ all AI calls, last 7 days | **90%+** |
| p50 / p90 latency per feature | Server time per AI request | p90 under 8 s for text features |
| AI cost per active user | Estimated from tokens × `MODEL_PRICES`, last 7 days | below the Plus price ÷ 30 per payer |
| 👍 rate per feature | 👍 ÷ (👍 + 👎) | **75%+**; under 60% means fix that feature first |
| Offer conversion | Paid ÷ saw the Plus offer | 2–5% in the test cohort |
| Top crashes | Crash signatures by count | none above 1% of daily users |

Rule: **don't count app opens as keyboard use.** Retention and weekly users only count sessions where someone typed.

---

## 2. Phases

### Days 1–30: validate (internal + closed test, 15–25 testers)
- Recruit testers who type a lot in Nepali/Hindi/English mixes: students, shop owners, office staff. Mix Android versions and cheap phones.
- Ask every tester to turn on **Share anonymous usage counts** (Home card or Privacy). Explain exactly what's shared ("See what's shared" shows the report).
- Run the interview guide (section 4) with 8–10 testers in week 2 and again in week 4.
- Fix: anything in Top crashes, any feature under 90% success or 60% 👍, any setup step where more than 20% drop off.
- Server: `PRO_OFFER_PERCENT=0` (no offers yet). `FREE_DAILY_COST_CAP_USD=0.05`.

### Days 31–60: focus
- Pick the **two flows** testers use most (dashboard: AI features by calls, and interviews) and polish only those.
  Likely candidates: Smart Reply from the keyboard, Tasks from text, Nepali typing.
- Cut or hide features with low use and low 👍. Fewer, better features improve retention more than new ones.
- Start the price test for a small cohort: `PRO_OFFER_PERCENT=20`, `PRO_OFFER_VARIANTS=A:intentkey_plus,B:intentkey_plus_b`
  (two Play products at different prices, or the same product with different copy). The offer card shows on Home; shows, taps and purchases appear under Monetization.
- Gate to move on: onboarding ≥ 70%, D7 ≥ 25% on the latest cohort, AI success ≥ 90%.

### Days 61–90: launch
- Production rollout in stages (section 3).
- Keep `PRO_OFFER_PERCENT` at the winning variant, or 100% if both convert.
- Weekly review (section 5).

---

## 3. Staged rollout and decision rules

| Stage | Who | Hold at least | Move up when | Roll back / pause when |
|---|---|---|---|---|
| Internal | You + 2–3 | 3 days | Smoke test passes on 2 phones | Any crash on start or in the keyboard |
| Closed | 15–25 testers | 14 days (Play minimum for personal accounts) | Targets in section 1 met or trending up 2 weeks running | Crash in Top crashes for >1% of daily users |
| Production 5% | New installs | 3 days | No new crash signature; AI success ≥ 90%; cost per active user within budget | New top crash, success < 85%, or cost per user > 2× budget |
| 20% → 50% → 100% | | 3 days each | Same | Same; halt the rollout in Play Console |

**Cost guardrails** on the service: `FREE_DAILY_COST_CAP_USD` and `PLUS_DAILY_COST_CAP_USD` stop any single install
from spending more than that per day (users see "You've reached today's AI limit"). The fast model falls back once
to `GEMINI_FALLBACK_MODEL` when overloaded; the Fallbacks column shows how often.

**Smoke test** (each build, real phone): set up from scratch → type in a chat app with IntentKey → Smart Reply →
Tasks panel adds a task with a reminder → reminder fires → Assistant answer → Make task → Your AI usage shows the actions →
Send feedback arrives on the dashboard.

---

## 4. Tester interview guide (20 minutes)

Run on a call or in person, with the tester's own phone. Don't demo; watch them use it. Take notes in their words.

**Warm-up (2 min)**
1. What apps do you type in most each day? In which languages?
2. Before IntentKey, how did you keep track of things you had to do?

**Setup (3 min)**
3. Think back to setting up IntentKey. Was any step confusing or slow? Where did you hesitate?
4. Did you switch back to your old keyboard at any point? When, and why?

**Daily use (8 min)**
5. Show me the last time IntentKey helped you. *(Let them open the app or keyboard.)*
6. Which feature would you miss most if it disappeared tomorrow? Which one could disappear and you'd not notice?
7. Have you turned a message into a task or reminder? Walk me through it. Did the reminder help?
8. When an AI answer was wrong or unhelpful, what happened? What did you do next?
9. Is there anything you expected IntentKey to do that it didn't?

**Trust (3 min)**
10. What do you think IntentKey sends to the internet, and what stays on your phone?
11. Is there anything about privacy that would stop you using it for work or family chats?

**Value (4 min)**
12. If IntentKey cost [Rs. 199] a month for more AI actions, would you pay? Why or why not? What would make it worth it?
13. Who else do you know who should use this? Would you tell them? *(If no: what's missing?)*
14. On a scale of 0–10, how disappointed would you be if you could no longer use IntentKey?

After each round, tag notes as **bug**, **confusion**, **missing**, **love** and count them. Fix the most common
confusion first. Cross-check with the dashboard: a feature people say they love should also show repeat use.

---

## 5. Weekly review (30 minutes, same day each week)

1. **Goals** card: which targets are met, which moved.
2. **Onboarding funnel**: the step with the biggest drop. One fix per week.
3. **Retention**: compare this week's D1/D7 to last week's cohort.
4. **AI features**: lowest success rate and lowest 👍; slowest p90; any fallback spikes.
5. **Cost per active user** against budget.
6. **Top crashes**: assign each new signature.
7. **Recent feedback**: read all of it; reply to testers who left a way to reach them.
8. Decide: one thing to fix, one thing to cut, one thing to try.

---

## 6. Service configuration for the beta

Set these in the production environment (not in the app):

| Variable | Beta value | Purpose |
|---|---|---|
| `METRICS_ADMIN_KEY` | long random string (24+ chars) | Opens `/admin/metrics` |
| `METRICS_FILE` | `data/metrics.json` (default) | Where counts are kept between restarts |
| `FREE_DAILY_COST_CAP_USD` | `0.05` | Daily AI spend cap per free install |
| `PLUS_DAILY_COST_CAP_USD` | `0.50` | Daily AI spend cap per Plus install |
| `GEMINI_FALLBACK_MODEL` | `gemini-3.5-flash-lite` (default) or `none` | One retry on a second model when the first is overloaded |
| `MODEL_PRICES` | JSON, e.g. `{"gemini-3.5-flash":{"input":0.3,"output":2.5}}` | USD per 1M tokens, to keep cost estimates accurate |
| `PRO_OFFER_PERCENT` | `0` → `20` in days 31–60 | Share of free installs that see the Plus offer |
| `PRO_OFFER_VARIANTS` | `A:intentkey_plus,B:intentkey_plus_b` | Offer variants and their Play product IDs |

---

## 7. Not in this 90-day plan

Kept for later, once retention and conversion targets hold:
- Desktop companion, email and calendar account integrations, a developer API (Layer 3).
- Accounts and sync across devices. Today everything personal stays on one phone, which is also the privacy promise.
- Response caching (would mean keeping text the service now discards).
