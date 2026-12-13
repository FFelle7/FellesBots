"""Sunstone Hoodoos - the desert centrepiece (see peaks.py)."""
import peaks

KEY = "desert"
TITLE = "Sunstone Hoodoos"
STYLE = peaks.Style(KEY, TITLE, **{'field': 'sand', 'fill': 'sandstone', 'subsoil': 'sandstone', 'floor': ['sand', 'sand', 'smooth_sandstone', 'sand', 'red_sand'], 'lane': ['cut_sandstone', 'smooth_sandstone', 'cut_sandstone'], 'rock': ['terracotta', 'orange_terracotta', 'red_sandstone', 'terracotta', 'brown_terracotta', 'yellow_terracotta', 'red_sandstone'], 'cap': 'smooth_red_sandstone', 'wood': 'acacia', 'rail': 'acacia_fence', 'lantern': 'lantern', 'crown': 'mesa', 'accent': 'white_terracotta'})


def build():
    return peaks.build(STYLE)
