"""Frost Peaks - the cold centrepiece (see peaks.py)."""
import peaks

KEY = "cold"
TITLE = "Frost Peaks"
STYLE = peaks.Style(KEY, TITLE, **{'field': 'snow_block', 'fill': 'dirt', 'subsoil': 'stone', 'floor': ['snow_block', 'snow_block', 'snow_block', 'packed_ice', 'snow_block'], 'lane': ['stone_bricks', 'stone_bricks', 'cracked_stone_bricks', 'polished_andesite'], 'rock': ['stone', 'andesite', 'stone', 'cobblestone', 'polished_andesite', 'stone', 'tuff'], 'cap': 'snow_block', 'wood': 'spruce', 'rail': 'spruce_fence', 'lantern': 'lantern', 'crown': 'ice', 'accent': 'mossy_cobblestone'})


def build():
    return peaks.build(STYLE)
