"""Verdant Crags - the temperate centrepiece (see peaks.py)."""
import peaks

KEY = "temperate"
TITLE = "Verdant Crags"
STYLE = peaks.Style(KEY, TITLE, **{'field': 'grass_block', 'fill': 'dirt', 'subsoil': 'stone', 'floor': ['grass_block', 'grass_block', 'moss_block', 'grass_block', 'coarse_dirt'], 'lane': ['cobblestone', 'mossy_cobblestone', 'gravel', 'stone_bricks'], 'rock': ['stone', 'andesite', 'stone', 'cobblestone', 'tuff', 'stone'], 'cap': 'moss_block', 'wood': 'oak', 'rail': 'oak_fence', 'lantern': 'lantern', 'crown': 'tree', 'accent': 'mossy_cobblestone'})


def build():
    return peaks.build(STYLE)
