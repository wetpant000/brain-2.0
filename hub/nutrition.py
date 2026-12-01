"""Approximate nutrition per typical serving (kcal, protein g, carbs g, fat g).
Values are rough averages for home/restaurant portions, good for a daily estimate, not medical use.
Aliases are matched as substrings, longest first, so 'masala dosa' wins over 'dosa'."""
import re

# name: (aliases, serving, kcal, protein, carbs, fat)
FOODS = {
    "idli": (["idli", "idly"], "1 piece", 58, 2, 12, 0.4),
    "masala dosa": (["masala dosa"], "1 dosa", 390, 7, 52, 16),
    "dosa": (["dosa", "dosai"], "1 dosa", 170, 4, 29, 4),
    "vada": (["medu vada", "vada", "vadai"], "1 piece", 135, 4, 14, 7),
    "sambar": (["sambar", "sambhar"], "1 bowl", 130, 6, 18, 4),
    "chutney": (["chutney"], "2 tbsp", 70, 1, 3, 6),
    "upma": (["upma"], "1 plate", 250, 6, 38, 8),
    "poha": (["poha"], "1 plate", 270, 5, 45, 8),
    "pongal": (["pongal"], "1 plate", 330, 9, 45, 13),
    "khichdi": (["khichdi", "khichri"], "1 plate", 300, 10, 50, 6),
    "chapati": (["chapati", "chapathi", "roti", "phulka"], "1 piece", 100, 3, 18, 2),
    "paratha": (["paratha", "parotta", "porotta"], "1 piece", 200, 4, 28, 8),
    "naan": (["naan"], "1 piece", 260, 8, 45, 5),
    "biryani": (["biryani", "biriyani"], "1 plate", 500, 20, 60, 18),
    "fried rice": (["fried rice"], "1 plate", 330, 8, 50, 10),
    "rice": (["rice"], "1 cup cooked", 205, 4, 45, 0.4),
    "dal": (["dal", "daal", "lentil"], "1 bowl", 180, 10, 26, 4),
    "rajma": (["rajma", "kidney bean"], "1 bowl", 210, 10, 32, 4),
    "chole": (["chole", "chana masala", "chickpea"], "1 bowl", 270, 11, 36, 9),
    "paneer butter masala": (["paneer butter masala", "butter paneer"], "1 bowl", 360, 14, 14, 28),
    "palak paneer": (["palak paneer"], "1 bowl", 280, 13, 12, 20),
    "paneer": (["paneer"], "1 bowl", 300, 14, 10, 22),
    "butter chicken": (["butter chicken"], "1 bowl", 440, 30, 12, 30),
    "chicken curry": (["chicken curry", "chicken"], "1 bowl", 300, 28, 8, 17),
    "curry": (["curry"], "1 bowl", 220, 8, 15, 14),
    "omelette": (["omelette", "omelet"], "2 eggs", 190, 13, 2, 15),
    "egg": (["egg"], "1 egg", 78, 6, 0.6, 5),
    "samosa": (["samosa"], "1 piece", 260, 4, 30, 14),
    "pav bhaji": (["pav bhaji"], "1 plate", 400, 10, 55, 16),
    "vada pav": (["vada pav"], "1 piece", 290, 7, 40, 11),
    "pani puri": (["pani puri", "golgappa", "puchka"], "6 pieces", 200, 4, 32, 6),
    "pizza": (["pizza"], "1 slice", 285, 12, 36, 10),
    "burger": (["burger"], "1 burger", 350, 17, 33, 17),
    "fries": (["fries", "french fries", "chips"], "1 medium", 365, 4, 48, 17),
    "sandwich": (["sandwich"], "1 sandwich", 250, 8, 35, 9),
    "pasta": (["pasta", "spaghetti", "macaroni"], "1 plate", 380, 13, 60, 9),
    "noodles": (["noodles", "chowmein", "maggi", "ramen"], "1 plate", 400, 9, 58, 14),
    "salad": (["salad"], "1 bowl", 120, 3, 12, 7),
    "soup": (["soup"], "1 bowl", 110, 4, 15, 4),
    "apple": (["apple"], "1 medium", 95, 0.5, 25, 0.3),
    "banana": (["banana"], "1 medium", 105, 1.3, 27, 0.4),
    "orange": (["orange"], "1 medium", 62, 1.2, 15, 0.2),
    "mango": (["mango"], "1 medium", 200, 2.8, 50, 1.3),
    "grapes": (["grape"], "1 cup", 104, 1, 27, 0.2),
    "cappuccino": (["cappuccino", "latte"], "1 cup", 110, 6, 10, 5),
    "coffee": (["coffee"], "1 cup with milk", 90, 3, 13, 3),
    "tea": (["tea", "chai"], "1 cup with milk", 100, 3, 15, 3),
    "juice": (["juice"], "1 glass", 110, 1, 26, 0.3),
    "milk": (["milk"], "1 glass", 150, 8, 12, 8),
    "curd": (["curd", "yogurt", "yoghurt", "dahi", "raita"], "1 bowl", 100, 6, 8, 5),
    "cake": (["cake", "pastry", "brownie"], "1 slice", 350, 4, 50, 15),
    "ice cream": (["ice cream"], "1 scoop", 140, 2.5, 17, 7),
    "chocolate": (["chocolate"], "1 bar", 230, 3, 25, 13),
    "biscuits": (["biscuit", "cookie"], "2 pieces", 100, 1.5, 14, 4.5),
    "bread": (["bread", "toast"], "1 slice", 80, 3, 15, 1),
    "gulab jamun": (["gulab jamun"], "1 piece", 150, 2, 20, 7),
    "jalebi": (["jalebi"], "2 pieces", 300, 2, 45, 13),
}

_ALIASES = sorted(((a, name) for name, v in FOODS.items() for a in v[0]), key=lambda x: -len(x[0]))
_NUM_WORDS = {"one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "a": 1, "an": 1, "half": 0.5}
FOOD_HINT = re.compile(r"\b(food|meal|plate|dish|bowl|breakfast|lunch|dinner|snack|eat|ate|eating|drink|cup)\b|"
                       + "|".join(re.escape(a) for a, _ in _ALIASES), re.I)


def match(item: str) -> str | None:
    low = item.lower()
    return next((name for alias, name in _ALIASES if re.search(r"\b" + re.escape(alias), low)), None)


def quantity(item: str) -> float:
    m = re.match(r"\s*(\d+(?:\.\d+)?|one|two|three|four|five|six|an?|half)\b", item.lower())
    if not m:
        return 1.0
    q = m.group(1)
    return float(q) if q[0].isdigit() else float(_NUM_WORDS[q])


def estimate(items: list[str]) -> dict:
    """[{'name','qty','kcal','protein','carbs','fat','matched'}] + totals."""
    rows, total = [], {"kcal": 0.0, "protein": 0.0, "carbs": 0.0, "fat": 0.0}
    for raw in items:
        name = match(raw)
        qty = quantity(raw)
        if name is None:
            rows.append({"name": raw.strip(), "qty": qty, "matched": False})
            continue
        _, serving, kcal, p, c, f = FOODS[name]
        row = {"name": name, "qty": qty, "serving": serving, "matched": True,
               "kcal": round(kcal * qty), "protein": round(p * qty, 1), "carbs": round(c * qty, 1), "fat": round(f * qty, 1)}
        for k in total:
            total[k] += row[k]
        rows.append(row)
    return {"items": rows, "total": {k: round(v, 1) for k, v in total.items()}}
