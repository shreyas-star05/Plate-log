# Micro Foods

Food first, body on the side: a food diary that takes a photo, your voice, a barcode or plain text, and a Body tab that
needs one weigh-in a week and nothing else. Everything is on your phone, with a copy in your own Google Sheet if you want.

The AI (Gemini, called by the app with your own free key) only names foods and reads pictures; kcal, protein, vitamins
and minerals come from a food list on the phone. When a dish is not in the list, the app uses the AI's own estimate and
marks it as one. You confirm everything before it is saved.

Release **0.3**.

## What it does

- **Log a meal**: photo, **Speak**, **Barcode**, a typed line ("2 bhakri, 1 katori pithla": plain lines are read on the
  phone, offline and without the AI), a favourite, your usual meals for that time of day, "same as the day before", or
  quick add. Counts, units and foods can be changed on one card.
- **Diary**: kcal ring, protein, carbs, fat and fibre against your targets, water in taps, supplements to tick, and
  **What can I eat now?**: foods that fit the kcal left, protein first, vegetarian only on the days you set (Mon, Thu).
- **Body**: share the Dr Trust app's result screen to Micro Foods (or pick a screenshot, or type it). Weight trend,
  body composition against a month ago, **what you really burn** (from your own food and weight, needs 14 days), gym days,
  progress photos that never leave the phone.
- **Galaxy Watch**: steps, sleep, resting heart rate and workouts through Health Connect, read only. A gym workout of 15
  minutes or more makes the day a gym day by itself.
- **Week**: kcal and protein per day, top foods, vitamins and minerals against the Indian allowances with foods that fill
  the gaps, water, steps and sleep. **Send to Claude** includes the food and the body numbers.
- **Foods**: barcode (Open Food Facts), nutrition label, or **My recipe** (ingredients in, one food out); 931 foods.
- **Outside the app**: a home screen widget (kcal and protein left, Log, Speak, water), long-press menu on the icon,
  and reminders that stay silent when the meal is already logged.
- **Settings**: Gemini key, Sheet, kitchen sizes, all targets, veg days, reminders, light or dark, backup and restore,
  the accuracy test.

Everything is saved on the phone first; the Sheet copy is sent when there is internet, and nothing is lost offline.

## Set it up

1. **Install the app.** Download `MicroFoods.apk` from the latest *Release* of this repo on your phone and install it
   (over the old one: your meals stay).
2. **Add your free Gemini key** (needed for photos and label scans). Open <https://aistudio.google.com/app/apikey>,
   sign in, *Create API key*, copy it. In the app: *Settings > Gemini key*, paste, *Save and test*. The key is stored
   encrypted on the phone and only ever sent to Google. No billing needed: on the free tier Google may use what you
   send to improve its products, so don't photograph anything private.
3. **Measure your kitchen** (once): fill your katori with water and weigh it (grams of water = ml); weigh one
   chapati. Type both into *Settings > Your kitchen*.
4. **Optional: the Google Sheet** (a copy of every meal, daily totals, and a Sunday report by email):
   1. Create a Google Sheet called *Micro Foods*. *Extensions > Apps Script*. Replace everything in `Code.gs` with
      [`apps-script/Code.gs`](apps-script/Code.gs). Save.
   2. Pick `firstTimeSetup` in the function box and press *Run*. Allow access when Google asks (tick every box: the
      Sheet, sending you the Sunday email, running on a schedule). Open *Execution log* and copy the **token**.
   3. *Deploy > New deployment > Web app*. Execute as: *Me*. Who has access: *Anyone*. Deploy, copy the **Web app
      URL**. ("Anyone" still needs the 40-character token; nothing works without both.)
   4. In the app: *Settings > Google Sheet*, paste both, tap *Save and check connections*.

Want to look around first? Type `demo` as the Gemini key and as the Sheet link: the app answers with sample data.

### Update the Sheet script (from 0.1 or 0.2)

Version 3 adds columns for water, body, watch, gym and supplements to the *Days* tab, and puts their averages in the
Sunday report. Your own notes and columns there stay.

1. Download `MicroFoods-sheet-script.zip` from the latest Release and open `Code.gs`.
2. In your Sheet: *Extensions > Apps Script*, select everything in `Code.gs`, paste the new one, Save.
3. *Deploy > Manage deployments >* pencil icon *> Version: New version > Deploy*. The link stays the same.

Until you update, meals and weight still reach the Sheet. After it, the app sends the earlier days again by itself.

## The accuracy test

Turn on *Settings > Test mode*. For 20 meals: weigh each item as you serve it, take the photo, add your usual hint,
and type the scale's grams into each item's *Weighed g* box before you confirm. *Settings > Accuracy test* then shows
the median error of four ways of getting grams (photo only, photo + hint, the AI's count x your sizes, and after your
fixes) and whether the pass line from the spec is met:

- median meal kcal and protein error 20% or less, day totals 15% or less (after your fixes)
- foods named right in at least 18 of 20 meals

The *Calibration* tab in the Sheet holds the same numbers row by row.

## What goes where in the Sheet

| Tab | What it holds |
| --- | --- |
| Log | One row per food item. `row_id` is made on the phone, so retries never duplicate. An edited meal's old rows are marked `replaced`, a deleted meal's `deleted`; totals count only `active` rows. `food_id` is `AI_ESTIMATE` for a dish not in the list and `QUICK_ADD` for typed totals. |
| Days | One row per date: day type, weight, water, body composition, waist, steps, sleep, resting heart rate, workout minutes, muscle groups, supplements. `notes` is yours. |
| Daily totals | A `QUERY` over Log: kcal, protein, carbs, fat, fibre per day, with day type and the gap to target. |
| Targets | 2,300 kcal and 175 g protein. Change them here and in the app. |
| Calibration | Every weighed item: weighed vs confirmed vs AI grams, with errors and medians. |
| Weekly report | Written every Sunday at 21:00 IST, and emailed to you. |

## Where the numbers come from

`data/foods.json` (931 foods) is built by `tools/build_foods.py`, then `tools/add_local_dishes.py`, from:

- the open [Indian Nutrient Databank](https://github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-) (recipes, per
  100 g): every recipe whose fat is 50 g per 100 g or less and whose kcal is within 15% of what its own protein,
  carbs, fat and fibre add up to (157 of 1,014 fail and are left out). 31 everyday dishes have Marathi and Hindi names
  added (poli, varan, amti, bhendi, matki usal, taak...).
- UK CoFID and USDA rows shipped in that repo (ghee, butter, oil, sugar, dahi, pav, peanuts, oats, coconut water...).
- USDA FoodData Central for boiled egg (INDB's 45 kcal per 100 g is wrong), milk, almonds, cashews, dates, chicken
  breast, boiled chickpeas, everyday fruit (banana, apple, mango, papaya, watermelon, guava, grapes, pomegranate,
  orange) and salad vegetables. USDA carbs include fibre, so available carbs are stored, like INDB.

`tools/add_local_dishes.py` adds what those lack: 22 Maharashtrian dishes (bhakri, pithla, zunka, thalipeeth, misal, vada
pav, sol kadhi, bharit, masale bhat...) worked out from raw ingredients and cooked weight, and basics such as plain paneer,
tofu, whey, soya chunks and egg white. Their source reads "Recipe estimate" or "Typical": homes and brands differ, so
scan or weigh your own where it matters. Daily allowances for vitamins and minerals: ICMR-NIN 2020, adult man.

A dish that is still not in the list uses the AI's own per-100 g estimate, marked "AI estimate" (in the Sheet:
`food_id` = `AI_ESTIMATE`). Barcodes come from [Open Food Facts](https://world.openfoodfacts.org), which people fill in.

Katori weights per ml (rice 0.8, poha 0.55, bhaji 0.6 to 0.9, dal 1.0) are estimates until the accuracy test
measures them. "Ghee roti" adds 1 tsp ghee per chapati unless your hint says otherwise ("half tsp ghee").

INDB states no licence, so this repo stays private.

## How it is tested

- `core` (pure Kotlin): 72 checks: the food list (values, portions, search by Marathi and Hindi names), the 4 AM day
  boundary, Gemini requests and replies (errors in plain words, model fallback, label reading), AI estimates and quick
  adds, edit and delete bookkeeping (including a meal edited while it was being sent), favourites, week stats, the
  CSV and Claude export, the accuracy report, and loading data saved by 0.1. Expected numbers are worked out by hand.
- `apps-script/test`: 16 tests run the script against in-memory fakes of Sheets and Mail: token, setup and formulas,
  append without duplicates, older Sheets getting new columns, `set_status`, days, and the weekly report.
- The emulator run (GitHub Actions) taps through every flow against `apps-script/test/server.js`: the real
  `Code.gs` on in-memory Sheets (answering through a redirect, like Google does) and a fake Gemini that refuses the
  first meal with a quota error, plus a stand-in for Open Food Facts and real Health Connect records. It checks the Sheet's rows after each step and publishes screenshots as a
  *UI check* pre-release.
  It then installs the shrunk release build over the test build and checks that it starts.
- *Actions > Live check* calls your deployed script the way the app does.

Build locally: `./gradlew :core:test :app:assembleRelease` and `node --test apps-script/test/run.js`.
