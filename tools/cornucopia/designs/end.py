"""Void Spires - the end centrepiece (see peaks.py)."""
import peaks

KEY = "end"
TITLE = "Void Spires"
STYLE = peaks.Style(KEY, TITLE, **{'field': 'end_stone', 'fill': 'end_stone', 'subsoil': 'end_stone', 'floor': ['end_stone', 'end_stone', 'end_stone_bricks', 'end_stone'], 'lane': ['purpur_block', 'end_stone_bricks', 'purpur_block'], 'rock': ['end_stone', 'end_stone', 'end_stone_bricks', 'end_stone', 'obsidian'], 'cap': 'end_stone_bricks', 'wood': 'pale_oak', 'rail': 'pale_oak_fence', 'lantern': 'lantern', 'crown': 'chorus', 'accent': 'crying_obsidian'})


def build():
    return peaks.build(STYLE)
