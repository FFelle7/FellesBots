"""Crimson Bastions - the nether centrepiece (see peaks.py)."""
import peaks

KEY = "nether"
TITLE = "Crimson Bastions"
STYLE = peaks.Style(KEY, TITLE, **{'field': 'crimson_nylium', 'fill': 'netherrack', 'subsoil': 'netherrack', 'floor': ['crimson_nylium', 'netherrack', 'crimson_nylium', 'soul_soil', 'blackstone'], 'lane': ['polished_blackstone_bricks', 'polished_blackstone', 'cracked_polished_blackstone_bricks'], 'rock': ['blackstone', 'basalt', 'blackstone', 'polished_basalt', 'netherrack', 'blackstone'], 'cap': 'crimson_nylium', 'wood': 'crimson', 'rail': 'crimson_fence', 'lantern': 'soul_lantern', 'crown': 'fungus', 'accent': 'gilded_blackstone'})


def build():
    return peaks.build(STYLE)
