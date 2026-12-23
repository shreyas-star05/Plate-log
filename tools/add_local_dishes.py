"""Adds what INDB lacks to data/foods.json: Maharashtrian dishes, high-protein basics, and vitamins/minerals for the
USDA basics. Safe to run again (it replaces its own rows).

Run after tools/build_foods.py:  python3 -I tools/add_local_dishes.py data/foods.json

A dish here is a recipe: grams of raw ingredients and the cooked weight they make. Its nutrients are the ingredients'
added up and divided by the cooked weight. Ingredient values: IFCT 2017 (ICMR-NIN) for grains, dals and vegetables,
USDA FoodData Central (SR Legacy) for the rest. Recipes differ between homes, so the source says "Recipe estimate".
"""
import json, sys

VERSION = '2026.12c'
M = ['calcium_mg', 'iron_mg', 'zinc_mg', 'magnesium_mg', 'potassium_mg', 'folate_ug', 'vitc_mg', 'vita_ug']
FOLATE_KEPT, VITC_KEPT = 0.6, 0.5  # what cooking leaves

# per 100 g raw: (kcal, protein, available carbs, fat, fibre), then calcium..vitamin A in the order of M
ING = {
    'jowar': ((334, 9.97, 67.7, 1.73, 10.2), (27.6, 3.95, 1.96, 133, 328, 39, 0, 0)),
    'bajra': ((348, 10.96, 61.8, 5.43, 11.5), (27.4, 6.42, 2.76, 124, 365, 36, 0, 0)),
    'nachni': ((321, 7.16, 66.8, 1.92, 11.2), (364, 4.62, 2.53, 146, 443, 35, 0, 0)),
    'rice': ((356, 7.94, 78.2, 0.52, 2.8), (7.5, 0.65, 1.21, 19, 108, 9, 0, 0)),
    'atta': ((320, 10.57, 64.2, 1.53, 11.4), (30.9, 4.1, 2.85, 125, 311, 29, 0, 0)),
    'besan': ((329, 21.55, 46.7, 5.31, 15.2), (46.3, 6.08, 3.65, 118, 935, 182, 0, 0)),
    'moth': ((330, 22.9, 46.5, 1.6, 15.0), (150, 10.9, 1.92, 381, 1191, 300, 0, 0)),
    'sev': ((550, 13.0, 42.0, 36.0, 6.0), (45, 4.0, 2.0, 80, 600, 60, 0, 0)),
    'pav': ((219, 7.9, 46.1, 1.6, 2.5), (100, 1.6, 0.6, 23, 120, 25, 0, 0)),
    'potato': ((70, 1.54, 14.9, 0.23, 1.7), (9.5, 0.57, 0.28, 24, 541, 15.5, 23, 0)),
    'onion': ((40, 1.1, 7.6, 0.1, 1.7), (23, 0.21, 0.17, 10, 146, 19, 7.4, 0)),
    'brinjal': ((25, 1.0, 2.9, 0.2, 3.0), (9, 0.23, 0.16, 14, 229, 22, 2.2, 1)),
    'coriander': ((23, 2.1, 0.9, 0.5, 2.8), (67, 1.77, 0.5, 26, 521, 62, 27, 337)),
    'peas': ((81, 5.4, 8.8, 0.4, 5.7), (25, 1.47, 1.24, 33, 244, 65, 40, 38)),
    'peanut': ((590, 25.7, 10.3, 49.8, 6.4), (52, 1.3, 3.3, 180, 730, 52, 0, 0)),
    'coconut': ((409, 3.84, 6.2, 41.0, 9.0), (14, 2.4, 1.1, 32, 356, 26, 3.3, 0)),
    'coconut_milk': ((230, 2.3, 3.3, 23.8, 2.2), (16, 1.64, 0.67, 37, 263, 16, 2.8, 0)),
    'sago': ((351, 0.2, 87.0, 0.2, 0.9), (20, 1.6, 0.1, 1, 11, 4, 0, 0)),
    'gul': ((354, 1.0, 85.0, 0.1, 0.0), (107, 4.6, 0.4, 115, 488, 14, 0, 0)),
    'dahi': ((79, 5.7, 7.8, 3.0, 0.0), (200, 0.1, 0.7, 19, 280, 18, 1, 28)),
    'oil': ((899, 0, 0, 99.9, 0), (0,) * 8),
    'soya_dry': ((345, 52.0, 22.0, 0.5, 13.0), None),
}

# id, name, other names, {ingredient: g}, cooked g, katori density (g per ml) or None, units
DISHES = [
    ('jowar_bhakri', 'Jowar bhakri', ['bhakri', 'jwari bhakri', 'jwarichi bhakri'], dict(jowar=60), 90, None, {'piece': 90}),
    ('bajra_bhakri', 'Bajra bhakri', ['bajrichi bhakri'], dict(bajra=60), 90, None, {'piece': 90}),
    ('tandul_bhakri', 'Rice bhakri', ['tandlachi bhakri', 'tandul bhakri'], dict(rice=55), 85, None, {'piece': 85}),
    ('nachni_bhakri', 'Nachni bhakri', ['ragi bhakri', 'ragi roti'], dict(nachni=60), 90, None, {'piece': 90}),
    ('pithla', 'Pithla', ['pithle', 'pitla', 'pitle'], dict(besan=50, oil=10, onion=40), 300, 1.0, {'bowl': 200}),
    ('zunka', 'Zunka', ['jhunka'], dict(besan=50, oil=15, onion=60), 170, 0.8, {}),
    ('thalipeeth', 'Thalipeeth', ['thalipith'], dict(jowar=20, bajra=15, besan=15, rice=10, atta=10, onion=30, oil=8), 120, None, {'piece': 110}),
    ('misal', 'Misal (without pav)', ['misal', 'kolhapuri misal', 'puneri misal'], dict(moth=40, oil=12, onion=40, coconut=8, sev=30), 330, 1.0, {'plate': 330, 'bowl': 330}),
    ('misal_pav', 'Misal pav (2 pav)', ['misal pav'], dict(moth=40, oil=12, onion=40, coconut=8, sev=30, pav=80), 410, None, {'plate': 410}),
    ('vada_pav', 'Vada pav', ['wada pav', 'vadapav'], dict(potato=60, besan=18, oil=10, pav=45, peanut=4), 135, None, {'piece': 135}),
    ('batata_vada', 'Batata vada', ['batata wada', 'aloo bonda'], dict(potato=50, besan=15, oil=9), 70, None, {'piece': 70}),
    ('kanda_bhaji', 'Kanda bhaji', ['onion pakoda', 'onion pakora', 'pakoda', 'pakora', 'bhajji'], dict(onion=50, besan=30, oil=14), 80, None, {'piece': 15, 'plate': 100}),
    ('kothimbir_vadi', 'Kothimbir vadi', ['kothimbir wadi', 'coriander vadi'], dict(besan=40, coriander=30, oil=8), 100, None, {'piece': 25}),
    ('sabudana_vada', 'Sabudana vada', ['sabudana wada'], dict(sago=35, potato=30, peanut=15, oil=10), 95, None, {'piece': 45}),
    ('modak', 'Ukdiche modak', ['modak'], dict(rice=15, coconut=12, gul=10), 45, None, {'piece': 45}),
    ('bharli_vangi', 'Bharli vangi', ['bharleli vangi', 'stuffed brinjal', 'vangi bhaji'], dict(brinjal=100, peanut=12, coconut=8, onion=20, oil=10), 160, 0.9, {}),
    ('bharit', 'Vangyache bharit', ['bharit', 'baingan bharta', 'baingan ka bharta'], dict(brinjal=150, oil=8, onion=30, peanut=5), 170, 0.9, {}),
    ('masale_bhat', 'Masale bhat', ['masala bhat', 'masala rice'], dict(rice=50, peas=25, onion=20, oil=10, coconut=5), 190, 0.7, {'plate': 250}),
    ('kadhi', 'Kadhi', ['takachi kadhi', 'dahi kadhi'], dict(dahi=100, besan=8, oil=4), 220, 1.0, {'bowl': 200}),
    ('sol_kadhi', 'Sol kadhi', ['solkadhi', 'kokum kadhi'], dict(coconut_milk=60), 200, 1.0, {'glass': 200}),
    ('besan_chilla', 'Besan chilla / dhirde', ['besan chilla', 'dhirde', 'besan cheela', 'chilla'], dict(besan=40, onion=20, oil=5), 90, None, {'piece': 90}),
    ('soya_chunks', 'Soya chunks, cooked', ['soya chunks', 'soyabean chunks', 'nutrela', 'soya vadi'], dict(soya_dry=50), 150, 0.6, {}),
]

# id, name, other names, group, source, per 100 g, vitamins/minerals or None, katori density, units
BASICS = [
    ('paneer', 'Paneer (plain)', ['paneer', 'raw paneer', 'fresh paneer', 'grilled paneer'], 'veg', 'Typical pack (minerals IFCT); scan yours for exact values',
     (289, 18.3, 3.0, 22.5, 0), (476, 0.9, 2.74, 27, 59, 93, 0, 0), 0.7, {'piece': 20}),
    ('tofu', 'Tofu, firm', ['tofu', 'soya paneer', 'soy paneer'], 'veg', 'USDA FDC (firm tofu)', (144, 17.3, 0.5, 8.7, 2.3), None, 0.7, {'piece': 20}),
    ('whey', 'Whey protein (typical)', ['whey', 'protein shake', 'whey shake', 'protein powder', 'whey protein'], 'veg', 'Typical label; scan yours for exact values',
     (400, 78.0, 8.0, 6.0, 0), None, None, {'scoop': 33}),
    ('greek_yogurt', 'Greek yogurt (plain)', ['greek yoghurt', 'greek curd', 'hung curd', 'chakka'], 'veg', 'USDA FDC 171304', (97, 9.0, 3.98, 5.0, 0),
     (100, 0, 0.52, 11, 141, 5, 0, 2), 1.05, {}),
    ('sprouts', 'Moong sprouts, raw', ['sprouts', 'mod aalele moong', 'moong sprouts'], 'veg', 'USDA FDC (mung sprouts, raw)', (30, 3.04, 4.14, 0.18, 1.8),
     (13, 0.91, 0.41, 21, 149, 61, 13.2, 1), 0.45, {}),
    ('roasted_chana', 'Roasted chana', ['phutane', 'futane', 'bhuna chana', 'chana dalia', 'daliya', 'roasted chickpeas'], 'veg', 'Recipe estimate (IFCT ingredients)',
     (360, 22.5, 47.0, 5.3, 16.0), (50, 6.3, 3.4, 130, 930, 100, 0, 0), 0.6, {}),
    ('flax', 'Flax seeds', ['jawas', 'alsi', 'flaxseed', 'flaxseeds'], 'veg', 'USDA FDC 169414', (534, 18.3, 1.6, 42.2, 27.3), (255, 5.73, 4.34, 392, 813, 87, 0.6, 0), 0.65, {}),
    ('egg_white', 'Egg white, boiled', ['egg whites', 'anda safed'], 'egg', 'USDA FDC 172183', (52, 10.9, 0.73, 0.17, 0), (7, 0.08, 0.03, 11, 163, 4, 0, 0), None, {'piece': 33}),
    ('brown_rice', 'Brown rice, cooked', ['brown rice'], 'veg', 'USDA FDC (medium grain, cooked)', (112, 2.32, 21.7, 0.83, 1.8), (10, 0.53, 0.62, 44, 79, 4, 0, 0), 0.8, {}),
    ('makhana', 'Makhana, roasted', ['makhana', 'fox nuts', 'lotus seeds'], 'veg', 'USDA FDC (lotus seeds, dried)', (332, 15.4, 57.0, 2.0, 7.0), None, 0.08, {}),
]

# USDA SR Legacy vitamins and minerals per 100 g for the basics build_foods.py adds without them (order of M)
USDA_MICROS = {
    'egg_boiled': (50, 1.19, 1.05, 10, 126, 44, 0, 149), 'milk': (113, 0.03, 0.37, 10, 132, 5, 0, 46),
    'almonds': (269, 3.71, 3.12, 270, 733, 44, 0, 0), 'banana': (5, 0.26, 0.15, 27, 358, 20, 8.7, 3),
    'apple': (6, 0.12, 0.04, 5, 107, 3, 4.6, 3), 'chicken_breast': (15, 1.04, 1.0, 29, 256, 4, 0, 6),
    'mango': (11, 0.16, 0.09, 10, 168, 43, 36.4, 54), 'papaya': (20, 0.25, 0.08, 21, 182, 37, 60.9, 47),
    'watermelon': (7, 0.24, 0.1, 10, 112, 3, 8.1, 28), 'guava': (18, 0.26, 0.23, 22, 417, 49, 228.3, 31),
    'grapes': (10, 0.36, 0.07, 7, 191, 2, 3.2, 3), 'pomegranate': (10, 0.3, 0.35, 12, 236, 38, 10.2, 0),
    'orange': (40, 0.1, 0.07, 10, 181, 30, 53.2, 11), 'cucumber': (16, 0.28, 0.2, 13, 147, 7, 2.8, 5),
    'tomato': (10, 0.27, 0.17, 11, 237, 15, 13.7, 42), 'onion': (23, 0.21, 0.17, 10, 146, 19, 7.4, 0),
    'carrot': (33, 0.3, 0.24, 12, 320, 19, 5.9, 835), 'chickpeas': (49, 2.89, 1.53, 48, 291, 172, 1.3, 1),
    'cashews': (37, 6.68, 5.78, 292, 660, 25, 0.5, 0), 'dates': (64, 0.9, 0.44, 54, 696, 15, 0, 7),
}


# plain everyday words that found nothing before ("1 glass milk", "2 paratha")
MORE_NAMES = {'milk': ['milk', 'glass of milk'], 'chapati': ['chapatis', 'poli'], 'rice': ['rice', 'plain bhat', 'bhat'], 'dal': ['daal', 'plain dal', 'toor dal amti'],
              'chicken_breast': ['chicken breast', 'chicken'], 'brown_bread': ['brown bread'], 'cheese': ['cheese'], 'oats': ['oats'], 'peanuts': ['peanuts', 'peanut'],
              'chocolate': ['chocolate'], 'ice_cream': ['ice cream'], 'digestive': ['digestive'], 'orange': ['orange'], 'pomegranate': ['pomegranate'], 'rajma': ['rajma chawal curry'],
              'chickpeas': ['chickpeas', 'boiled chickpeas', 'kala chana', 'black chana'], 'aloo_sabzi': ['potato bhaji', 'aloo bhaji'], 'dahi': ['plain curd', 'yoghurt'],
              'honey': ['honey'], 'almonds': ['almond'], 'cashews': ['cashews'], 'dates': ['date'], 'pav_bhaji': ['bhaji for pav']}


def row(fid, name, aliases, group, source, n, micros, dens, units):
    units = {k: float(v) for k, v in units.items()}
    assumed = list(units)
    if dens:
        units.update(katori=round(150 * dens, 1), tsp=round(5 * dens, 2), tbsp=round(15 * dens, 2))
        assumed += ['katori', 'tsp', 'tbsp']
    kcal, p, c, f, fib = n
    atw = 4 * p + 4 * c + 9 * f + 2 * fib
    assert abs(atw - kcal) / kcal <= 0.15, (fid, kcal, atw)
    return dict(id=fid, name=name, aliases=aliases, group=group, source=source, kcal=round(kcal, 2), protein_g=round(p, 2), carbs_g=round(c, 2),
                fat_g=round(f, 2), fibre_g=round(fib, 2), micros=micros or {}, units=units, katori_g_per_ml=dens, assumed=assumed)


def main(path):
    d = json.load(open(path))
    new = []
    for fid, name, al, recipe, cooked, dens, units in DISHES:
        n = [sum(ING[i][0][k] * g for i, g in recipe.items()) / cooked for k in range(5)]
        mic = None
        if all(ING[i][1] for i in recipe):
            v = [sum(ING[i][1][k] * g for i, g in recipe.items()) / cooked for k in range(8)]
            v[5] *= FOLATE_KEPT
            v[6] *= VITC_KEPT
            mic = dict(zip(M, [round(x, 2) for x in v]))
        new.append(row(fid, name, al, 'veg', 'Recipe estimate (IFCT/USDA ingredients)', n, mic, dens, units))
    for fid, name, al, group, source, n, mic, dens, units in BASICS:
        new.append(row(fid, name, al, group, source, n, dict(zip(M, mic)) if mic else None, dens, units))
    ids = {f['id'] for f in new}
    foods = [f for f in d['foods'] if f['id'] not in ids]
    taken = {a for f in new for a in [f['name'].lower()] + f['aliases']}
    for f in foods:
        if f['id'] in USDA_MICROS:
            f['micros'] = dict(zip(M, USDA_MICROS[f['id']]))
        f['aliases'] = list(dict.fromkeys(f['aliases'] + MORE_NAMES.get(f['id'], [])))
        # a name now owned by a real entry must not also point at an approximation ("misal usal" stays on matki)
        f['aliases'] = [a for a in f['aliases'] if a not in taken]
    # new dishes go right after the hand-picked foods, before the long INDB tail
    cut = next(i for i, f in enumerate(foods) if f['id'].startswith(('asc', 'bfp', 'osr')))
    d['foods'] = foods[:cut] + new + foods[cut:]
    d['version'] = VERSION
    json.dump(d, open(path, 'w'), indent=0, ensure_ascii=False, separators=(',', ':'))
    print(f"{len(d['foods'])} foods, {len(new)} added")
    for f in new:
        u, g = next(iter(f['units'].items()))
        print(f"  {f['name']:28s} {f['kcal']:5.0f} kcal {f['protein_g']:5.1f} P /100 g | 1 {u} {g:.0f} g = {f['kcal']*g/100:.0f} kcal, {f['protein_g']*g/100:.1f} P")


if __name__ == '__main__':
    main(sys.argv[1])
