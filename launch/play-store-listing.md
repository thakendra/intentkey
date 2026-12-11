# IntentKey — Google Play listing (v1.2, online edition)

Written for **v1.2**: the keyboard plus the daily assistant (planner, reminders, notes, Assistant),
with online AI through the IntentKey service (Gemini). Copy each section into the matching page in
Play Console. Replace anything in `[brackets]`.

**Positioning:** *IntentKey — from typing to getting things done.* An AI keyboard connected to a
personal assistant: write a message, turn it into a task, get reminded, and follow up, without
switching apps. Lead with outcomes (replies written, tasks captured, typing in Nepali, Hindi,
Bengali and Urdu from English letters). Don't lead with "AI".

> **Before you submit:**
> - The production service runs on a **paid Gemini API tier** (see the privacy policy note).
> - `intentkeyApiUrl`, `intentkeyPrivacyPolicyUrl` and `intentkeySupportEmail` point at production.
> - Subscriptions are on (`intentkeyEnableSubscriptions=true`) only once the Plus product exists in Play Console.

---

## 1. Main store listing  (Grow → Store presence → Main store listing)

**App name** (max 30)
```
IntentKey: AI Smart Keyboard
```

**Short description** (max 80)
```
All-in-one AI keyboard: replies, writing, tasks, themes, voice, Nepali & Hindi
```

**Full description** (max 4,000)
```
IntentKey is the all-in-one AI smart keyboard. Reply, write, translate, plan and ask for help without leaving the app you're typing in.

AI THAT WORKS INSIDE EVERY APP
• Smart Reply: type a few rough words ("cant come sick") or copy a message, and get three ready-to-send replies in your tone
• Ask AI: ask anything, explain a message, summarize, finish your sentence or weigh pros and cons
• Write for me: a few words become an email, message, leave letter, application or follow-up
• AI edits with a preview first: Fix, Shorten, Warmer, Formal, Clarify and Translate
• Meaning Lock keeps names, numbers, dates, amounts and "not" safe in every edit
• Web answers with sources, for quick facts without opening a browser

AI ASSISTANT AND DAILY PLANNER
• Chat with an assistant that plans your day, drafts letters and explains things; chats are saved on your phone only
• Tasks from text: find to-dos in any message and add them with a tap
• Reminders, a week calendar and today's plan on Home
• Turn any AI answer into a task or a note

TYPE IN YOUR LANGUAGE
• Type Nepali, Hindi, Bengali and Urdu with English letters and get the right script
• Mix English and your language naturally; IntentKey learns your spellings
• Voice typing with a review step before anything is inserted

IMAGES, STUDY AND STYLE
• Ask AI about a screenshot or photo
• Study helper: flashcards and quizzes from a page photo
• AI Theme Creator and Theme Studio: describe a look and get a keyboard theme, previewed on the real keys
• Fonts-friendly typing, emoji, one-handed mode and adjustable key height

PRIVATE BY DESIGN
• No account, no ads
• Typing stays on your phone; online AI only sends the text you choose, after you allow it
• See every online action in "What was sent", and your usage in "Your AI usage"
• Zero-Trace mode, on-device AI where supported, and plain typing in password fields
• Undo and Text History for everything, including AI edits

Free includes [30] AI actions a day. IntentKey Plus gives you up to [500] a day.
```

**App icon:** `graphics/icon-512.png` (512 × 512 PNG)
**Feature graphic:** `graphics/feature-graphic-1024x500.png` (1024 × 500 PNG). Refresh it with the new tagline before launch.
**Phone screenshots:** 2–8 required; see section 9.

---

## 2. Store settings  (Grow → Store presence → Store settings)

| Field | Value |
|---|---|
| App or game | App |
| Category | **Productivity** |
| Tags (up to 5) | Keyboard · Productivity · Writing · To-do list · Personal assistant (pick the closest matches Play offers) |
| Email | `[support@yourdomain or a Gmail address]` |
| Website | `[your website, optional]` |

---

## 3. Release notes for v1.2  (max 500)
```
New in IntentKey 1.2
• Assistant chats are saved on your phone; pick up any chat later
• Turn any AI answer into a task or a note, and ask the Assistant about a task or note
• Your AI usage: today's allowance and what you used this week
• Rate AI answers with 👍/👎 and send feedback from Settings
• Optional anonymous usage counts to help us fix setup and crashes (off by default)
• Fields stay above the keyboard on every screen
```

---

## 4. App content  (Policy → App content)

### Privacy policy
URL of the hosted `privacy-policy.html`: `[https://...]`

### App access
**All functionality is available without any access restrictions.** (No login.)

### Ads
**No**, the app does not contain ads.

### Content rating (IARC questionnaire)
- Category: **All Other App Types** (productivity)
- Violence, sexuality, language, controlled substances, gambling: **No** to all
- Users interact or exchange content with other users? **No**
- Shares the user's location with other users? **No**
- Purchases of digital goods? **Yes** (IntentKey Plus subscription)
- Does the app generate content with AI? **Yes**: answer the generative-AI questions (text and images, with safety filters on the provider and an in-app report option through Send feedback)

### Target audience
- Target ages: **16–17, 18 and over** (AI chat features; keeps clear of the Families policy)
- Could the app unintentionally appeal to children? **No**

### Advertising ID
**No**. The manifest removes the `AD_ID` permission.

### Data safety
Answer from what the app actually does (see the privacy policy). Re-check Google's ML Kit disclosure before submitting.

**Does your app collect or share any of the required user data types?** → **Yes**
**Is all of the user data collected by your app encrypted in transit?** → **Yes**
**Do you provide a way for users to request that their data is deleted?** → **Yes** (Privacy → Delete server data; and by email)

| Category | Data type | Collected | Shared | Ephemeral | Optional? | Purpose |
|---|---|---|---|---|---|---|
| Messages | Other in-app messages (text sent to online features) | Yes | No (Google processes it as a service provider) | **Yes** | Optional (online features are opt-in) | App functionality |
| Photos and videos | Photos (image and study features) | Yes | No | **Yes** | Optional | App functionality |
| App activity | Other user-generated content (feedback messages) | Yes | No | No | Optional | Analytics, app functionality |
| App activity | App interactions (opt-in usage counts, ratings) | Yes | No | No | Optional | Analytics |
| App info and performance | Crash logs (opt-in crash signatures) | Yes | No | No | Optional | Analytics |
| App info and performance | Diagnostics (ML Kit library) | Yes | No | No | Required | Analytics |
| Device or other IDs | Device or other IDs (random install ID; ML Kit identifiers) | Yes | No | No | Required | App functionality, analytics |
| Financial info | Purchase history (Plus subscription status) | Yes | No | No | Optional | App functionality |

Do **not** tick: Personal info, Contacts, Location, Audio (speech is handled by the phone's speech service), Calendar (the app only opens your calendar app), Web history, Health.

### Permissions you'll be asked about
- `RECORD_AUDIO`: dictation and voice input only, requested on first use.
- `POST_NOTIFICATIONS`: task reminders the user turns on.
- `RECEIVE_BOOT_COMPLETED`: restores scheduled reminders after a restart.
- `INTERNET`: online features, opt-in usage counts, feedback, on-device model downloads.

---

## 5. Testing and rollout

See `beta-plan.md` for the full 90-day plan. In Play Console:

1. **Internal testing**: you and 2–3 people. Install from the testing link; run the smoke test in `beta-plan.md`.
2. **Closed testing**: 15–25 recruited testers (personal accounts need **at least 12 testers opted in for 14 days** before production).
3. **Production, staged**: 5% → 20% → 50% → 100%, moving up only when the gates in `beta-plan.md` hold.

## 6. App signing

- Enroll in **Play App Signing**: Google keeps the app signing key; you keep an **upload key**.
- Create the upload key once (keep the file and both passwords safe and backed up):
  ```
  keytool -genkeypair -v -keystore intentkey-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
  ```
- Never commit the `.jks` file or its passwords.

## 7. Pre-launch checklist

- [ ] Signed release tested on a real phone, against the production service
- [ ] Production service on a paid Gemini tier, with `FREE_DAILY_COST_CAP_USD` / `PLUS_DAILY_COST_CAP_USD` set
- [ ] `METRICS_ADMIN_KEY` set; `/admin/metrics` reachable only by you
- [ ] Privacy policy hosted; URL in the app (`intentkeyPrivacyPolicyUrl`) and in Play
- [ ] Support email in the app (`intentkeySupportEmail`) and in Play
- [ ] Plus product `[intentkey_plus]` created in Play Console; subscriptions enabled in the build
- [ ] Icon, refreshed feature graphic and 2–8 screenshots uploaded
- [ ] Data safety, content rating, target audience, ads, app access completed
- [ ] Closed test: 12+ testers for 14 days
- [ ] Version code/name raised (3 / 1.2.0)

## 8. Graphic requirements

| Asset | Requirement | File |
|---|---|---|
| App icon | 512 × 512 PNG, 32-bit, ≤ 1 MB | `graphics/icon-512.png` |
| Feature graphic | 1024 × 500 PNG or JPEG, no transparency | `graphics/feature-graphic-1024x500.png` |
| Phone screenshots | 2–8, each side 320–3840 px, long side ≤ 2× short side | export at 1080 × 2160 |

## 9. Screenshot plan

Emulator screenshots are 1080 × 2400 (over 2:1); export them at **1080 × 2160**. Suggested order and captions:

1. Home with today's tasks: "From typing to getting things done"
2. Keyboard Smart Reply in a chat: "The right reply, in your tone"
3. Keyboard Tasks panel adding two tasks: "Turn messages into tasks"
4. Nepali typed in English letters: "Type your language with English letters"
5. Assistant drafting a letter, with Make task: "Ask, draft, then make it a task"
6. Calendar week view with reminders: "Reminders at the right time"
7. Your AI usage: "See exactly what you use"
8. Privacy screen: "Private by design"
