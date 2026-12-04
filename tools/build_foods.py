"""Builds data/foods.json, the food list Micro Foods ships with.

Run:  python3 -I tools/build_foods.py <INDB repo dir> data/foods.json
Source: github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB- (INDB.xlsx = 1,014 recipes, UK_fct.xlsx,
US_fct.xlsx) plus a few USDA FoodData Central rows for everyday basics INDB lacks (milk, almonds, banana...).

Only INDB rows that pass two checks are used: fat <= 50 g/100 g (frying oil counted as eaten fails this) and
kcal within 15% of 4P + 4C + 9F + 2 fibre. The ~40 foods eaten most at home are curated by hand (names,
Marathi/Hindi aliases, katori density); the rest come in with their INDB names.
"""
import json, re, sys
import pandas as pd

MICROS = ['calcium_mg', 'iron_mg', 'zinc_mg', 'magnesium_mg', 'potassium_mg', 'folate_ug', 'vitc_mg', 'vita_ug']
VERSION = '2026.12b'
TSP_ML, KATORI_DEFAULT_ML = 5.0, 150.0

# ---------------------------------------------------------------------------------------------------------
# Curated: id, INDB code, display name, aliases (Marathi / Hindi / English), group, katori g per ml (assumed),
# piece g (None = take INDB's serving). Ids are kept stable so meals logged earlier still resolve.
CURATED_INDB = [
    ('chapati', 'ASC096', 'Chapati', ['poli', 'roti', 'phulka', 'chapathi'], 'veg', None, 36),
    ('rice', 'ASC113', 'Rice, boiled', ['bhaat', 'chawal', 'plain rice', 'steamed rice', 'white rice'], 'veg', 0.8, None),
    ('poha', 'BFP044', 'Poha', ['kanda poha', 'pohe'], 'veg', 0.55, None),
    ('veg_poha', 'BFP045', 'Vegetable poha', ['batata poha', 'mixed veg poha'], 'veg', 0.55, None),
    ('upma', 'BFP039', 'Upma', ['rava upma', 'suji upma', 'uppit'], 'veg', 0.6, None),
    ('veg_upma', 'BFP043', 'Vegetable upma', ['veg uppit'], 'veg', 0.6, None),
    ('khichdi', 'BFP144', 'Khichdi', ['khichadi', 'dal khichdi', 'plain khichdi'], 'veg', 1.0, None),
    ('sabudana_khichdi', 'OSR099', 'Sabudana khichdi', ['sago khichdi'], 'veg', 0.7, None),
    ('bhindi', 'BFP269', 'Bhendi bhaji', ['bhindi', 'okra', 'bhindi fry', 'bhendi'], 'veg', 0.7, None),
    ('aloo_sabzi', 'BFP239', 'Batata bhaji', ['aloo sabzi', 'potato sabzi', 'batata'], 'veg', 0.9, None),
    ('aloo_matar', 'ASC190', 'Aloo matar', ['batata vatana', 'potato peas'], 'veg', 1.0, None),
    ('cabbage', 'ASC173', 'Kobi bhaji', ['cabbage sabzi', 'patta gobhi', 'kobi'], 'veg', 0.6, None),
    ('aloo_methi', 'ASC175', 'Methi batata', ['aloo methi', 'methi bhaji'], 'veg', 0.7, None),
    ('palak_paneer', 'ASC215', 'Palak paneer', ['spinach paneer'], 'veg', 1.0, None),
    ('paneer_curry', 'ASC195', 'Paneer curry', ['paneer bhaji', 'paneer masala', 'paneer sabzi'], 'veg', 1.0, None),
    ('rajma', 'ASC165', 'Rajma', ['rajma curry', 'kidney beans'], 'veg', 1.0, None),
    ('moong_whole', 'ASC156', 'Moong usal', ['whole moong', 'moong', 'sprouted moong usal', 'moong sabzi'], 'veg', 1.0, None),
    ('matki', 'ASC158', 'Matki usal', ['moth', 'matki', 'misal usal', 'matki chi usal'], 'veg', 1.0, None),
    ('masoor', 'ASC157', 'Masoor', ['whole masoor', 'masoor usal'], 'veg', 1.0, None),
    ('moong_dal', 'ASC151', 'Moong dal', ['dhuli moong', 'yellow moong dal'], 'veg', 1.0, None),
    ('dal', 'ASC155', 'Dal / varan', ['dal', 'varan', 'amti', 'toor dal', 'tur dal', 'mixed dal', 'dal tadka', 'dal fry'], 'veg', 1.0, None),
    ('omelette', 'ASC061', 'Omelette', ['plain omelette', 'omlet', 'anda omelette', 'egg omelette'], 'egg', None, None),
    ('egg_curry', 'BFP240', 'Egg curry', ['anda curry', 'egg masala'], 'egg', 1.0, None),
    ('chicken_curry', 'ASC240', 'Chicken curry', ['chicken rassa', 'chicken masala', 'chicken gravy'], 'nonveg', 1.0, None),
    ('fish_curry', 'ASC246', 'Fish curry', ['machli curry', 'fish rassa'], 'nonveg', 1.0, None),
    ('curd_rice', 'ASC126', 'Curd rice', ['dahi bhaat'], 'veg', 0.9, None),
    ('chaas', 'ASC022', 'Chaas', ['taak', 'buttermilk', 'salted lassi'], 'veg', 1.0, None),
    ('shrikhand', 'OSR024', 'Shrikhand', [], 'veg', 1.1, None),
    ('thepla', 'OSR104', 'Methi thepla', ['thepla'], 'veg', None, None),
    ('pav_bhaji', 'OSR112', 'Pav bhaji (bhaji)', ['pav bhaji'], 'veg', 1.0, None),
    ('chai', 'ASC001', 'Chai', ['chaha', 'tea', 'milk tea', 'garam chai'], 'veg', 1.0, None),
]

# UK CoFID (McCance & Widdowson) and USDA rows shipped inside the INDB repo (UK_fct.xlsx / US_fct.xlsx)
CURATED_TABLE = [
    ('UK', 'dahi', 'L520', 'Dahi (plain curd)', ['curd', 'dahi', 'yogurt', 'dahi katori'], 'veg', 1.03, None),
    ('UK', 'ghee', 'T506', 'Ghee', ['toop', 'tup'], 'addon', 0.91, None),
    ('UK', 'butter', 'T500', 'Butter', ['loni', 'amul butter'], 'addon', 0.95, None),
    ('UK', 'oil', 'T508', 'Oil', ['tel', 'sunflower oil', 'cooking oil'], 'addon', 0.92, None),
    ('UK', 'sugar', 'I502', 'Sugar', ['sakhar', 'cheeni'], 'addon', 0.85, None),
    ('UK', 'pav', 'U511', 'Pav / white bread', ['pav', 'ladi pav', 'bread', 'bun', 'slice bread', 'white bread'], 'veg', None, 40),
    ('UK', 'brown_bread', 'U501', 'Brown bread', ['wheat bread', 'atta bread'], 'veg', None, 28),
    ('UK', 'peanuts', 'B505', 'Peanuts, roasted', ['shengdana', 'moongphali'], 'veg', 0.6, None),
    ('UK', 'peanut_butter', 'B504', 'Peanut butter', ['pb'], 'veg', 1.08, None),
    ('UK', 'oats', 'A508', 'Oats (dry)', ['porridge oats', 'rolled oats'], 'veg', 0.4, None),
    ('UK', 'digestive', 'U500', 'Digestive biscuit', ['marie biscuit', 'biscuit'], 'veg', None, 15),
    ('UK', 'honey', 'I507', 'Honey', ['madh', 'shahad'], 'addon', 1.4, None),
    ('UK', 'jaggery_sugar_brown', 'I503', 'Brown sugar / gul', ['gul', 'jaggery', 'gud'], 'addon', 0.85, None),
    ('UK', 'cheese', 'L500', 'Cheese (cheddar)', ['cheese slice', 'processed cheese'], 'veg', None, 20),
    ('UK', 'ice_cream', 'I501', 'Ice cream (vanilla)', ['icecream'], 'veg', 0.55, None),
    ('UK', 'chocolate', 'I509', 'Chocolate (plain)', ['dark chocolate'], 'veg', None, 10),
    ('UK', 'cola', 'V503', 'Cola / soft drink', ['coke', 'pepsi', 'thums up', 'cold drink'], 'veg', 1.0, None),
    ('UK', 'orange_juice', 'E518', 'Orange juice', ['mosambi juice', 'fresh juice'], 'veg', 1.0, None),
    ('UK', 'mozzarella', 'L503', 'Mozzarella', ['pizza cheese'], 'veg', 0.45, None),
    ('US', 'coconut_water', 'H508', 'Coconut water', ['naral pani', 'nariyal pani'], 'veg', 1.0, None),
    ('US', 'mixed_nuts', 'H505', 'Mixed nuts', ['dry fruits', 'mix dry fruits'], 'veg', 0.6, None),
    ('US', 'chia', 'H506', 'Chia seeds', [], 'veg', 0.6, None),
]

# USDA FoodData Central (SR Legacy), per 100 g: kcal, protein, carbs, fat, fibre
USDA = [
    dict(id='egg_boiled', name='Boiled egg', aliases=['egg', 'anda', 'ukadlela anda', 'boiled egg'], group='egg',
         source='USDA FDC 173424', n=(155.0, 12.58, 1.12, 10.61, 0.0), units={'piece': 50.0}, dens=None),
    dict(id='milk', name='Milk (about 3% fat)', aliases=['dudh', 'doodh', 'toned milk', 'full cream milk', 'cow milk'], group='veg',
         source='USDA FDC 171265 (whole milk, 3.25% fat)', n=(61.0, 3.15, 4.8, 3.25, 0.0), units={'glass': 250.0, 'cup': 150.0}, dens=1.03),
    dict(id='almonds', name='Almonds', aliases=['badam'], group='veg',
         source='USDA FDC 170567', n=(579.0, 21.15, 21.55, 49.93, 12.5), units={'piece': 1.2}, dens=None),
    dict(id='banana', name='Banana', aliases=['keli', 'kela'], group='veg',
         source='USDA FDC 173944', n=(89.0, 1.09, 22.84, 0.33, 2.6), units={'piece': 118.0}, dens=None),
    dict(id='apple', name='Apple', aliases=['safarchand', 'seb'], group='veg',
         source='USDA FDC 171688', n=(52.0, 0.26, 13.81, 0.17, 2.4), units={'piece': 180.0}, dens=None),
    dict(id='chicken_breast', name='Chicken breast, cooked', aliases=['grilled chicken', 'boiled chicken', 'chicken tikka'], group='nonveg',
         source='USDA FDC 171477 (roasted, meat only)', n=(165.0, 31.02, 0.0, 3.57, 0.0), units={'piece': 120.0}, dens=None),
    # everyday fruit and salad vegetables (raw), and boiled chickpeas, which INDB's recipe list does not have
    dict(id='mango', name='Mango', aliases=['amba', 'aam', 'hapus', 'alphonso'], group='veg',
         source='USDA FDC 169910', n=(60.0, 0.82, 14.98, 0.38, 1.6), units={'piece': 200.0, 'cup': 165.0}, dens=None),
    dict(id='papaya', name='Papaya', aliases=['papai', 'papita'], group='veg',
         source='USDA FDC 169926', n=(43.0, 0.47, 10.82, 0.26, 1.7), units={'cup': 145.0, 'plate': 250.0}, dens=None),
    dict(id='watermelon', name='Watermelon', aliases=['kalingad', 'tarbooz'], group='veg',
         source='USDA FDC 167765', n=(30.0, 0.61, 7.55, 0.15, 0.4), units={'piece': 280.0, 'cup': 152.0}, dens=None),
    dict(id='guava', name='Guava', aliases=['peru', 'amrood'], group='veg',
         source='USDA FDC 173044', n=(68.0, 2.55, 14.32, 0.95, 5.4), units={'piece': 100.0}, dens=None),
    dict(id='grapes', name='Grapes', aliases=['draksha', 'angoor'], group='veg',
         source='USDA FDC 174683', n=(69.0, 0.72, 18.1, 0.16, 0.9), units={'cup': 150.0, 'piece': 5.0}, dens=None),
    dict(id='pomegranate', name='Pomegranate seeds', aliases=['dalimb', 'anar', 'anaar', 'pomegranate'], group='veg',
         source='USDA FDC 169134', n=(83.0, 1.67, 18.7, 1.17, 4.0), units={'cup': 174.0, 'piece': 280.0}, dens=None),
    dict(id='orange', name='Orange / mosambi', aliases=['santra', 'mosambi', 'narangi', 'sweet lime'], group='veg',
         source='USDA FDC 169097 (orange)', n=(47.0, 0.94, 11.75, 0.12, 2.4), units={'piece': 130.0}, dens=None),
    dict(id='cucumber', name='Cucumber', aliases=['kakdi', 'kheera', 'salad cucumber'], group='veg',
         source='USDA FDC 168409', n=(15.0, 0.65, 3.63, 0.11, 0.5), units={'piece': 300.0, 'cup': 120.0}, dens=None),
    dict(id='tomato', name='Tomato', aliases=['tamatar', 'tomato slices'], group='veg',
         source='USDA FDC 170457', n=(18.0, 0.88, 3.89, 0.2, 1.2), units={'piece': 120.0}, dens=None),
    dict(id='onion', name='Onion', aliases=['kanda', 'pyaz', 'onion slices'], group='veg',
         source='USDA FDC 170000', n=(40.0, 1.1, 9.34, 0.1, 1.7), units={'piece': 110.0}, dens=None),
    dict(id='carrot', name='Carrot', aliases=['gajar'], group='veg',
         source='USDA FDC 170393', n=(41.0, 0.93, 9.58, 0.24, 2.8), units={'piece': 60.0}, dens=None),
    dict(id='chickpeas', name='Chickpeas, boiled', aliases=['chole', 'kabuli chana', 'chana', 'boiled chana', 'chhole'], group='veg',
         source='USDA FDC 173757', n=(164.0, 8.86, 27.42, 2.59, 7.6), units={'katori': 0.0}, dens=0.8),
    dict(id='cashews', name='Cashews', aliases=['kaju', 'cashew'], group='veg',
         source='USDA FDC 170162', n=(553.0, 18.22, 30.19, 43.85, 3.3), units={'piece': 1.5}, dens=None),
    dict(id='dates', name='Dates', aliases=['khajur', 'khajoor'], group='veg',
         source='USDA FDC 168191 (medjool)', n=(277.0, 1.81, 74.97, 0.15, 6.7), units={'piece': 8.0}, dens=None),
]

# Portion sizes for INDB recipes whose own serving is not one person's portion (grams for one piece / cup)
EXTRA_UNITS = {'BFP431': {'piece': 60.0}, 'ASC467': {'piece': 70.0}, 'ASC002': {'cup': 150.0}}

# Marathi / everyday names for INDB recipes that are not in the curated list above
EXTRA_ALIASES = {
    'ASC467': ['puran poli', 'puranpoli'], 'ASC293': ['sheera', 'rava sheera', 'suji halwa'],
    'ASC059': ['egg bhurji', 'anda bhurji'], 'ASC097': ['paratha', 'plain paratha'], 'ASC114': ['pulao'],
    'BFP134': ['jeera rice'], 'BFP148': ['dosa', 'sada dosa'], 'ASC146': ['masala dosa'], 'ASC144': ['idli'],
    'ASC167': ['sambar', 'sambhar'], 'ASC123': ['veg biryani', 'biryani'], 'BFP431': ['samosa'],
    'ASC021': ['lassi', 'sweet lassi'], 'ASC002': ['coffee', 'nescafe'], 'BFP008': ['filter coffee', 'black coffee'],
}

# INDB serving names -> the units the app and the model use. Others (dish, jar, souffle cup) are not one portion.
SERVING_UNITS = {
    'bowl': 'bowl', 'curry bowl': 'bowl', 'small bowl': 'bowl', 'plate': 'plate', 'tea cup': 'cup', 'cup': 'cup',
    'glass': 'glass', 'tall glass': 'glass', 'tablespoon': 'tbsp',
    'piece': 'piece', 'biscuit': 'piece', 'cookie': 'piece', 'triangle': 'piece', 'toasted triangle': 'piece',
    'slice': 'piece', 'large slice': 'piece', 'sandwich': 'piece', 'parantha': 'piece', 'egg': 'piece', 'ladoo': 'piece',
    'burfi': 'piece', 'dosa': 'piece', 'pancake': 'piece', 'tart': 'piece', 'pastry': 'piece', 'pie': 'piece',
    'omelette': 'piece', 'thepla': 'piece', 'chapati': 'piece', 'idli': 'piece', 'roll': 'piece', 'kebab': 'piece',
}
WET = re.compile(r'dal|curry|sabzi|subzi|bhaji|raita|kadhi|kadi|sambar|soup|kheer|khichdi|khichri|khitchdi|korma|stew|rasam|payasam|dalia|daliya|porridge|chutney', re.I)
DRY = re.compile(r'rice|pulao|biryani|biriyani|poha|upma|chiwda|salad|chaat|chat|sundal|halwa|sheera|bhel', re.I)
NONVEG = re.compile(r'chicken|mutton|lamb|fish|prawn|shrimp|meat|keema|kheema|crab|pork|beef|ham|bacon', re.I)
EGG = re.compile(r'\begg|anda|omelet', re.I)


def checks(kcal, p, c, f, fib):
    atw = 4 * c + 4 * p + 9 * f + 2 * (fib or 0)
    return kcal > 0 and abs(atw - kcal) / kcal <= 0.15


def num(r, k):
    v = pd.to_numeric(r.get(k), errors='coerce') if k in r else float('nan')
    return 0.0 if pd.isna(v) else round(float(v), 3)


def clean_aliases(name):
    """'Boiled rice (Uble chawal)' -> ['uble chawal']; 'Chapati/Roti' -> ['chapati', 'roti']."""
    out = []
    for part in re.findall(r'\(([^)]*)\)', name):
        out += [a.strip().lower() for a in re.split(r'[/,]', part) if a.strip()]
    base = re.sub(r'\([^)]*\)', '', name).strip()
    if '/' in base:
        out += [a.strip().lower() for a in base.split('/') if a.strip()]
    return [a for a in dict.fromkeys(out) if 2 < len(a) <= 40]


def indb_units(r, piece=None):
    units = {}
    if piece:
        units['piece'] = float(piece)
    kcal = float(r['energy_kcal'])
    if pd.notna(r.get('unit_serving_energy_kcal')) and kcal > 0:
        g = float(r['unit_serving_energy_kcal']) / kcal * 100
        u = SERVING_UNITS.get(str(r['servings_unit']).strip().lower())
        if u == 'piece' and not piece and 3 <= g <= 400:
            units['piece'] = round(g, 1)
        elif u and u != 'piece' and 5 <= g <= 450:  # INDB servings above 450 g are not one person's portion
            units[u] = round(g, 1)
    return units


def food(fid, name, aliases, group, source, n, micros, units, dens, assumed):
    units = dict(units)
    if dens is not None:
        units['katori'] = round(KATORI_DEFAULT_ML * dens, 1)
        units['tsp'] = round(TSP_ML * dens, 2)
        units['tbsp'] = round(3 * TSP_ML * dens, 2)
        assumed = list(dict.fromkeys(assumed + ['katori', 'tsp', 'tbsp']))
    kcal, p, c, f, fib = n
    return dict(id=fid, name=name, aliases=aliases, group=group, source=source, kcal=kcal, protein_g=p, carbs_g=c,
                fat_g=f, fibre_g=fib, micros=micros, units=units, katori_g_per_ml=dens, assumed=assumed)


def main(src, out):
    indb = pd.read_excel(f'{src}/INDB.xlsx').set_index('food_code')
    tables = {'UK': pd.read_excel(f'{src}/UK_fct.xlsx').set_index('food_code'),
              'US': pd.read_excel(f'{src}/US_fct.xlsx').set_index('food_code')}
    foods, used_codes = [], set()

    for fid, code, name, al, grp, dens, piece in CURATED_INDB:
        r = indb.loc[code]
        n = tuple(num(r, k) for k in ['energy_kcal', 'protein_g', 'carb_g', 'fat_g', 'fibre_g'])
        assert n[3] <= 50 and checks(n[0], n[1], n[2], n[3], n[4]), fid
        units = indb_units(r, piece)
        if units.get('glass', 0) > 300:  # INDB's 'tall glass' servings; a home glass is about 250 ml
            units['glass'] = 250.0
        foods.append(food(fid, name, al + [a for a in clean_aliases(r['food_name']) if a not in al], grp, f'INDB {code}', n,
                          {m: num(r, m) for m in MICROS}, units, dens, ['piece'] if piece else []))
        used_codes.add(code)

    for tab, fid, code, name, al, grp, dens, piece in CURATED_TABLE:
        r = tables[tab].loc[code]
        n = tuple(num(r, k) for k in ['energy_kcal', 'protein_g', 'carb_g', 'fat_g', 'fibre_g'])
        if tab == 'US':  # USDA carbohydrate 'by difference' includes fibre; store available carbs like INDB and UK
            n = (n[0], n[1], round(max(0.0, n[2] - n[4]), 3), n[3], n[4])
        assert checks(n[0], n[1], n[2], n[3], n[4]), (fid, n)
        units = {'piece': float(piece)} if piece else {}
        label = 'UK CoFID' if tab == 'UK' else 'USDA'
        foods.append(food(fid, name, al, grp, f'{label} {code} (via INDB repo)', n, {m: num(r, m) for m in MICROS},
                          units, dens, ['piece'] if piece else []))

    for u in USDA:
        kcal, p, c, f, fib = u['n']
        n = (kcal, p, round(max(0.0, c - fib), 3), f, fib)  # by-difference carbs include fibre; store available carbs
        assert checks(*n), u['id']
        units = {k: v for k, v in u['units'].items() if v > 0}
        foods.append(food(u['id'], u['name'], u['aliases'], u['group'], u['source'], n, {}, units, u['dens'],
                          list(units.keys())))

    # every other INDB recipe that passes both checks, under its own name
    skipped = 0
    for code, r in indb.iterrows():
        if code in used_codes:
            continue
        n = tuple(num(r, k) for k in ['energy_kcal', 'protein_g', 'carb_g', 'fat_g', 'fibre_g'])
        if n[3] > 50 or not checks(n[0], n[1], n[2], n[3], n[4]):
            skipped += 1
            continue
        name = re.sub(r'\s+', ' ', str(r['food_name'])).strip()
        units = {**indb_units(r), **EXTRA_UNITS.get(code, {})}
        if units.get('glass', 0) > 300:  # INDB's 'tall glass' servings; a home glass is about 250 ml
            units['glass'] = 250.0
        dens = None
        if any(k in units for k in ('bowl', 'plate')) or WET.search(name) or DRY.search(name):
            dens = 1.0 if WET.search(name) else 0.6 if DRY.search(name) else 0.9
        if not units and dens is None:
            dens = 0.9  # a dish with no usable serving: at least let katori and grams work
        grp = 'nonveg' if NONVEG.search(name) else 'egg' if EGG.search(name) else 'veg'
        al = EXTRA_ALIASES.get(code, []) + [a for a in clean_aliases(name) if a not in EXTRA_ALIASES.get(code, [])]
        foods.append(food(code.lower(), name, al, grp, f'INDB {code}', n, {m: num(r, m) for m in MICROS},
                          units, dens, []))

    ids = [f['id'] for f in foods]
    assert len(ids) == len(set(ids)), 'duplicate ids'
    json.dump({'version': VERSION, 'katori_default_ml': KATORI_DEFAULT_ML, 'foods': foods}, open(out, 'w'), indent=0,
              ensure_ascii=False, separators=(',', ':'))
    print(f'{len(foods)} foods -> {out} ({skipped} INDB rows failed the checks and were left out)')


if __name__ == '__main__':
    main(sys.argv[1], sys.argv[2])
