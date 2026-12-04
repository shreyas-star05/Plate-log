# Micro Foods

Photo of a meal in, nutrients out: a food diary on your phone, with a copy in your own Google Sheet if you want one.
The AI (Gemini, called by the app with your own free key) only names the items and guesses portions; kcal and
protein come from a food list on the phone. When a dish is not in the list, the app uses the AI's own estimate and
marks it as one. You confirm every portion before anything is saved.

Release **0.2**.

## What it does

- **Log a meal** from a photo, a typed line ("3 chapati, 1 katori varan, ghee roti"), a favourite, a recent meal,
  a quick add (just kcal and protein, for a restaurant thali), or by picking foods yourself.
- **Check the meal** on one card: change counts with + and -, swap a food, change the unit, add or remove lines.
- **Diary for any day**: ‹ › or tap the date. Log for an earlier day, edit or delete a meal, log it again, save it as
  a favourite. Day type (Gym, Rest...) and weight per day.
- **Week**: kcal and protein per day against your targets, gym vs rest days, protein by meal, the foods giving the
  most kcal and protein, weight change. **Send to Claude** (or copy) sends the week with exact questions; **CSV file**
  for anything else.
- **Foods**: scan a packaged food's nutrition label (whey, oats, biscuits) and check the numbers; your foods and
  favourite meals; look up any of the 899 foods.
- **Settings**: Gemini key, Google Sheet, *Save and check connections* (says in plain words what works and what does
  not), your katori and chapati sizes, targets, the accuracy test.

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

### Update the Sheet script (if you set it up with 0.1)

The 0.1 script read photos itself and needed Drive and outside-request permissions; that is what failed with "You do
not have permission to call UrlFetchApp.fetch". Version 2 needs neither, and it accepts edits and deletes from the app.

1. Download `MicroFoods-sheet-script.zip` from the latest Release and open `Code.gs`.
2. In your Sheet: *Extensions > Apps Script*, select everything in `Code.gs`, paste the new one, Save.
3. *Deploy > Manage deployments >* pencil icon *> Version: New version > Deploy*. The link stays the same.
4. If Google asks for permission, tick every box. You can delete the `GEMINI_API_KEY` script property; it is no
   longer used.

Until you update, meals still reach the Sheet; only edits and deletes wait (the app says so).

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
| Days | Day type (Gym, Rest, Travel, Outside food, Festival) and weight, one row per date. |
| Daily totals | A `QUERY` over Log: kcal, protein, carbs, fat, fibre per day, with day type and the gap to target. |
| Targets | 2,300 kcal and 175 g protein. Change them here and in the app. |
| Calibration | Every weighed item: weighed vs confirmed vs AI grams, with errors and medians. |
| Weekly report | Written every Sunday at 21:00 IST, and emailed to you. |

## Where the numbers come from

`data/foods.json` (899 foods) is built by `tools/build_foods.py` from:

- the open [Indian Nutrient Databank](https://github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-) (recipes, per
  100 g): every recipe whose fat is 50 g per 100 g or less and whose kcal is within 15% of what its own protein,
  carbs, fat and fibre add up to (157 of 1,014 fail and are left out). 31 everyday dishes have Marathi and Hindi names
  added (poli, varan, amti, bhendi, matki usal, taak...).
- UK CoFID and USDA rows shipped in that repo (ghee, butter, oil, sugar, dahi, pav, peanuts, oats, coconut water...).
- USDA FoodData Central for boiled egg (INDB's 45 kcal per 100 g is wrong), milk, almonds, cashews, dates, chicken
  breast, boiled chickpeas, everyday fruit (banana, apple, mango, papaya, watermelon, guava, grapes, pomegranate,
  orange) and salad vegetables. USDA carbs include fibre, so available carbs are stored, like INDB.

Not in any of these: bhakri, misal, pithla, zunka, thalipeeth, vada pav, sol kadhi and more. For those the app uses the
AI's own per-100 g estimate and marks the line "AI estimate" (in the Sheet: `food_id` = `AI_ESTIMATE`). Add packaged
foods from their label in *Foods*.

Katori weights per ml (rice 0.8, poha 0.55, bhaji 0.6 to 0.9, dal 1.0) are estimates until the accuracy test
measures them. "Ghee roti" adds 1 tsp ghee per chapati unless your hint says otherwise ("half tsp ghee").

INDB states no licence, so this repo stays private.

## How it is tested

- `core` (pure Kotlin): 55 checks: the food list (values, portions, search by Marathi and Hindi names), the 4 AM day
  boundary, Gemini requests and replies (errors in plain words, model fallback, label reading), AI estimates and quick
  adds, edit and delete bookkeeping (including a meal edited while it was being sent), favourites, week stats, the
  CSV and Claude export, the accuracy report, and loading data saved by 0.1. Expected numbers are worked out by hand.
- `apps-script/test`: 15 tests run the script against in-memory fakes of Sheets and Mail: token, setup and formulas,
  append without duplicates, older Sheets getting new columns, `set_status`, days, and the weekly report.
- The emulator run (GitHub Actions) taps through every flow against `apps-script/test/server.js`: the real
  `Code.gs` on in-memory Sheets (answering through a redirect, like Google does) and a fake Gemini that refuses the
  first meal with a quota error. It checks the Sheet's rows after each step and publishes screenshots as a
  *UI check* pre-release.
- *Actions > Live check* calls your deployed script the way the app does.

Build locally: `./gradlew :core:test :app:assembleRelease` and `node --test apps-script/test/run.js`.
