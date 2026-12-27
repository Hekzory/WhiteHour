"""Untimed views of the shipped structure templates, after the original routes."""

import motion

# The five fronts face west. Stagger them so the next roof stays out of frame.
# X, Z, village wood, surface (None keeps the flat world's grass).
WORKSHOPS = {
    "plains": (164, 4, "oak", None),
    "taiga": (157, -25, "spruce", "podzol"),
    "desert": (150, -54, "jungle", "sand"),
    "savanna": (171, 33, "acacia", None),
    "snowy": (178, 62, "spruce", "snow_block"),
}
# Origin, instrument, inscription offset, local camera (eye X/Y/Z, yaw, pitch).
# The higher angles show the basin and the four colours of the dial.
RUINS = {
    "outpost": ((122, 68, -54), "lantern", (7, 2, 5), (7, 5.5, 13.7, 163, 10)),
    "niche": ((126, 49, 8), "lantern", (3, 2, 3), (5.25, 4.8, 9.4, 164, 10)),
    "marks": ((123, 68, -9), "gauge", (4, 2, 6), (9, 9.7, 12.5, 151, 32)),
    "mosaic": ((122, 68, 31), "clock", (4, 2, 4), (7.5, 12, 11, 156, 50)),
}
SCENES = (*(f"workshop_{biome}" for biome in WORKSHOPS), *RUINS, "workshop_inside")
# Keep the player on the gravel for subsequent hand shots, beyond Jade's reach.
ANCHOR = dict(x=157.5, y=70, z=8.5, yaw=-90, pitch=1)


def tree(place, x, z, wood):
    # Layered crowns are repeatable across worlds, unlike /place feature.
    radii = {"oak": (2, 2, 1), "spruce": (3, 2, 2, 1, 1, 0), "acacia": (3, 2)}
    place(f"fill {x} 70 {z} {x} 73 {z} {wood}_log", "Successfully filled")
    for y, r in enumerate(radii[wood], 74):
        place(f"fill {x-r} {y} {z-r} {x+r} {y} {z+r} {wood}_leaves[persistent=true]", "Successfully filled")


def workshops(place):
    for biome, (x, z, wood, ground) in WORKSHOPS.items():
        if ground:
            place(f"fill {x-8} 69 {z-12} {x+19} 69 {z+16} {ground}", "Successfully filled")
            place(f"fill {x-2} 70 {z-12} {x+19} 70 {z-10} {ground}", "Successfully filled")
        if biome == "desert":
            place(f"fill {x+3} 70 {z-6} {x+3} 72 {z-6} cactus", "Successfully filled")
            place(f"fill {x+8} 70 {z+13} {x+8} 71 {z+13} cactus", "Successfully filled")
        else:
            tree(place, x+4, z-6, wood)
            tree(place, x+10, z+13, wood)
        place(f"fill {x-9} 69 {z+3} {x-1} 69 {z+5} gravel", "Successfully filled")
        place(f"place template whitehour:workshop/{biome} {x} 69 {z}", "Loaded template")
        # Direct template placement bypasses the village jigsaw processor.
        place(f"setblock {x} 69 {z+4} {wood}_stairs[facing=east]", "Changed the block")


def ruins(place):
    x, _, z = RUINS["outpost"][0]
    place(f"fill {x+3} 69 {z-16} {x+5} 69 {z+17} gravel", "Successfully filled")
    tree(place, x-5, z-6, "spruce")
    tree(place, x+11, z-2, "spruce")

    # Carve a chamber in the existing stone, with a stepped lip around the
    # rear wall. Invisible light blocks leave the niche itself untouched.
    x, y, z = RUINS["niche"][0]
    place(f"fill {x-6} {y+2} {z+1} {x+12} {y+8} {z+12} air", "Successfully filled")
    place(f"fill {x-4} {y+2} {z+1} {x-1} {y+5} {z+3} tuff", "Successfully filled")
    place(f"fill {x+7} {y+2} {z+1} {x+10} {y+3} {z+2} andesite", "Successfully filled")
    place(f"fill {x-6} {y+7} {z+1} {x+9} {y+8} {z+3} stone", "Successfully filled")
    place(f"setblock {x+2} {y+5} {z+5} light[level=14]", "Changed the block")
    place(f"setblock {x+7} {y+3} {z+5} light[level=9]", "Changed the block")
    for name, ((x, y, z), *_) in RUINS.items():
        place(f"place template whitehour:{name} {x} {y} {z}", "Loaded template")


def capture(client, check, shot):
    check("whitehour stop", "White Hour · clear")
    check("time set 10000", "10000")
    check("forceload add 112 -80 207 79", "Marked")
    check("execute if loaded 207 69 79", "Test passed", retry=True)
    check("execute if loaded 112 69 -80", "Test passed", retry=True)
    with check.batch() as place:
        workshops(place)
        ruins(place)
    check("tp Capture {x} {y} {z} {yaw} {pitch}".format(**ANCHOR), "Teleported")

    def view(name, origin, instrument, inscription, camera):
        x, y, z = origin
        dx, dy, dz, yaw, pitch = camera
        marker = [a + b for a, b in zip(origin, inscription)]
        eye = dict(x=x+dx, y=y+dy, z=z+dz, yaw=yaw, pitch=pitch)
        motion.request(client, name=name, camera=eye, marker=marker, instrument=instrument, **ANCHOR)
        shot(name)

    for biome, (x, z, *_) in WORKSHOPS.items():
        front = (-5.5, 4.75, 8.5, -117, 7) if biome == "desert" else (-6, 4.75, 9, -116, 4)
        view(f"workshop_{biome}", (x, 69, z), "lantern", (3, 1, 3), front)
    for name, site in RUINS.items():
        view(name, *site)
    x, z, *_ = WORKSHOPS["plains"]
    view("workshop_inside", (x, 69, z), "lantern", (3, 1, 3), (3.55, 2.55, 6.5, -160, 12))
