"""Writes the face, src/main/res/raw/watchface.xml: its ticks are too many to keep by hand.

    python make.py                    after a change here
    python make.py fonts OUTFIT.ttf   also cuts the fonts again, from the variable Outfit (needs fonttools)

Names shown in the editor are in src/main/res/values/strings.xml.
"""
import sys
from pathlib import Path

# ---- For a face of your own, change these. ----

TICKS = 36  # on each side

# The colors a side can have: on a dark look, and darker on a light one. A new one needs a name in strings.xml.
COLORS = {
    "green": ("#FF7EDC9A", "#FF0A6638"),
    "gold": ("#FFFFCF70", "#FF7A4B00"),
    "sky": ("#FF9CD0FF", "#FF1557B0"),
    "coral": ("#FFFF8A80", "#FFB3202C"),
    "orange": ("#FFFF9F5A", "#FF9A3D00"),
    "white": ("#FFF5F7F9", "#FF1A1C1F"),
}

# Ground, unlit tick, time and values, and whether it is a light look.
LOOKS = {
    "black": ("#FF06080B", "#FF2B313A", "#FFF5F7F9", False),
    "dark_gray": ("#FF2A2C2F", "#FF4C4F54", "#FFF5F7F9", False),
    "light_gray": ("#FFDADCDF", "#FFB0B3B8", "#FF1A1C1F", True),
    "slate": ("#FFA9B5C3", "#FF8F9CAC", "#FF142338", True),
}

# The color of a side and its source, until someone picks others. The sources every watch has, such as WATCH_BATTERY, are at
# https://developer.android.com/reference/wear-os/wff/complication/default-provider-policy
# They give steps without a scale, so Samsung's own, which has one, is tried first.
LEFT = ("sky", {
    "primaryProvider": "com.samsung.android.wear.shealth/com.samsung.android.wear.shealth.complications.steps.StepsComplicationProviderService",
    "primaryProviderType": "RANGED_VALUE",
    "defaultSystemProvider": "STEP_COUNT",
    "defaultSystemProviderType": "SHORT_TEXT",
})
RIGHT = ("gold", {"defaultSystemProvider": "WATCH_BATTERY", "defaultSystemProviderType": "RANGED_VALUE"})

# The size of a value by its number of characters. The widest one, such as 40000, must fit its 76 or it is cut off.
SIZES = {2: 42, 3: 38, 4: 30, 5: 24, 6: 20, 7: 19}

# ---- The drawing. ----

RES = Path(__file__).parent / "src/main/res"
GROUND, UNLIT, INK, IS_LIGHT, GLOW = (f"[CONFIGURATION.look.{n}]" for n in range(5))
ALL = 'x="0" y="0" width="480" height="480"'
TEXT = "[COMPLICATION.TEXT]"
IMAGE = "[COMPLICATION.MONOCHROMATIC_IMAGE]"

# How many ticks are lit: the value from 0 to all, rounded. A source with another range is brought to it.
LIT = ("floor(clamp(([COMPLICATION.RANGED_VALUE_VALUE] - [COMPLICATION.RANGED_VALUE_MIN])"
       " / ([COMPLICATION.RANGED_VALUE_MAX] - [COMPLICATION.RANGED_VALUE_MIN]), 0, 1) * %d + 0.5)" % TICKS)


def tick(angle, inner, width, color="#FFFFFFFF", extra=""):
    """One tick, from 233 off the centre inwards. Drawn upright and then turned: the watch draws a slanted line with jagged edges."""
    height = 233 - inner + 8
    return (f'<PartDraw x="236" y="3" width="8" height="{height}" pivotX="0.5" pivotY="{237 / height:.4f}" angle="{angle:g}">{extra}'
            f'<Line startX="4" startY="4" endX="4" endY="{height - 4}"><Stroke color="{color}" thickness="{width}" cap="ROUND" /></Line></PartDraw>\n')


def transform(target, value):
    return f'<Transform target="{target}" value="{value}" />'


def sheet(color, extra=""):
    return f'<PartDraw {ALL}{extra}><Rectangle {ALL}><Fill color="{color}" /></Rectangle></PartDraw>'


def in_color(side, shapes):
    """White shapes in the color of a side. Its shade depends on two choices, the color and the look, and the format
    cannot ask for one of them, so the shapes are cut out of a sheet: the shade for dark looks, and over it, only if
    the look is light, the one for light looks."""
    return f"""
                <Group name="{side}_beam" {ALL}>
                    {sheet(f"[CONFIGURATION.{side}Color.0]")}
                    <Group name="{side}_light" {ALL}>
                        {sheet(f"[CONFIGURATION.{side}Color.1]")}
                        {sheet(IS_LIGHT, ' renderMode="MASK"')}
                    </Group>
                    <Group name="{side}_shapes" {ALL} renderMode="MASK">
                        {shapes}
                    </Group>
                </Group>"""


def side(slot, name, first, last, x, inwards, source):
    """One side: its unlit ticks, always there, and the slot that lights them with whatever source was picked."""
    step = (last - first) / (TICKS - 1)
    angles = [first + step * i for i in range(TICKS)]
    start, end = min(first, last), max(first, last)
    # Three characters or more need the room towards the middle.
    move = transform("x", f"{x - 50} + (textLength({TEXT}) &gt; 2 ? {inwards} : 0)")

    def cover(extra=""):
        """Takes away the unlit ticks where lit ones come, or they shine through."""
        return (f'<Arc centerX="240" centerY="240" width="450" height="450" startAngle="{start - 2}" endAngle="{end + 2}">{extra}'
                f'<Stroke color="{GROUND}" thickness="26" /></Arc>')

    icon = f"""
                        <Group name="{name}_icon" x="{x - 50}" y="194" width="100" height="32">{move}
                            <PartImage x="34" y="0" width="32" height="32"><Image resource="{IMAGE}" /></PartImage>
                        </Group>"""
    # One text for each size, and only the one that fits the length is seen. Not a Condition: the watch does not ask
    # it again when a value grows by a digit.
    lengths = [0, *sorted(SIZES)[:-1], 99]
    texts = "".join(f"""
                    <PartText x="12" y="0" width="76" height="60" alpha="0">{transform("alpha", f"textLength({TEXT}) &gt; {over} &amp;&amp; textLength({TEXT}) &lt;= {to} ? 255 : 0")}
                        <Text align="CENTER" maxLines="1" ellipsis="TRUE">
                            <Font family="value" size="{SIZES[n]}" color="{INK}"><Template>%s<Parameter expression="{TEXT}" /></Template></Font>
                        </Text>
                    </PartText>""" for n, over, to in zip(sorted(SIZES), lengths, lengths[1:]))
    # Without an icon the value moves up to the middle.
    value = f"""
                <Group name="{name}_value" x="{x - 50}" y="221" width="100" height="60">{move}{transform("y", f"{IMAGE} == null ? 200 : 221")}{texts}
                </Group>"""
    # Brighter towards the last one lit, which is longer.
    beam = "".join(
        tick(a, 207, 5, extra=transform("alpha", f"{LIT} &gt; {i} ? 255 * (0.35 + 0.65 * {i} / clamp({LIT} - 1, 1, {TICKS})) : 0"))
        for i, a in enumerate(angles)
    ) + tick(first, 194, 6.5, extra=transform("alpha", f"{LIT} &gt; 0 ? 255 : 0") + transform("angle", f"{first} + {step:g} * ({LIT} - 1)"))
    return f"""
        <Group name="{name}_off" {ALL}>
            <Variant mode="AMBIENT" target="alpha" value="0" />
            {"".join(tick(a, 217, 3.6, UNLIT) for a in angles)}
        </Group>
        <ComplicationSlot slotId="{slot}" name="{name}" displayName="{name}" supportedTypes="RANGED_VALUE SHORT_TEXT EMPTY" {ALL}>
            <DefaultProviderPolicy {" ".join(f'{k}="{v}"' for k, v in source.items())} />
            <!-- What the slot draws is cut to this shape, and a tap inside it opens the source. -->
            <BoundingArc centerX="240" centerY="240" width="480" height="480" thickness="132" startAngle="{start - 3}" endAngle="{end + 3}" />
            <Variant mode="AMBIENT" target="alpha" value="0" />
            <!-- A scale fills the beam. -->
            <Complication type="RANGED_VALUE">
                <PartDraw {ALL} alpha="0">{transform("alpha", f"{LIT} &gt; 0 ? 255 : 0")}
                    {cover(transform("endAngle" if step > 0 else "startAngle", f"{first} + {step:g} * ({LIT} - 0.5)"))}
                </PartDraw>{in_color(name, beam + icon)}{value}
            </Complication>
            <!-- A plain value has no scale: the whole side glows evenly. -->
            <Complication type="SHORT_TEXT">
                <PartDraw {ALL}>{cover()}</PartDraw>{in_color(name, "".join(tick(a, 207, 5, GLOW) for a in angles) + icon)}{value}
            </Complication>
        </ComplicationSlot>
"""


def clock(hour, minute, hour_color, minute_color, ambient):
    alpha, value = (' alpha="0"', 255) if ambient else ("", 0)
    # Text stands in the middle of its box: 178 high, the baselines are at 212 and 352.
    return f"""
        <DigitalClock x="110" y="46" width="260" height="340"{alpha}>
            <Variant mode="AMBIENT" target="alpha" value="{value}" />
            <TimeText format="hh" hourFormat="SYNC_TO_DEVICE" align="CENTER" x="0" y="0" width="260" height="200">
                <Font family="{hour}" size="178" color="{hour_color}" />
            </TimeText>
            <TimeText format="mm" align="CENTER" x="0" y="140" width="260" height="200">
                <Font family="{minute}" size="178" color="{minute_color}" />
            </TimeText>
        </DigitalClock>
"""


def choice(name, default, options):
    lines = "".join(f'\n            <ColorOption id="{n}" displayName="{n}" colors="{" ".join(colors)}" />' for n, colors in options.items())
    return f"""
        <ColorConfiguration id="{name}" displayName="{name}" defaultValue="{default}">{lines}
        </ColorConfiguration>"""


def face():
    # The last one is how strongly a side without a scale glows: softer than a full scale, and more on a light ground, where it fades.
    looks = {n: (*colors, *(("#FFFFFFFF", "#A6FFFFFF") if light else ("#00FFFFFF", "#73FFFFFF"))) for n, (*colors, light) in LOOKS.items()}
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Written by make.py: change it there. Drawn on 480 x 480. The fonts are cut from Outfit (FONT_LICENSE.txt). -->
<WatchFace width="480" height="480" clipShape="CIRCLE">
    <Metadata key="CLOCK_TYPE" value="DIGITAL" />
    <Metadata key="PREVIEW_TIME" value="10:08:00" />
    <UserConfigurations>{choice("look", next(iter(LOOKS)), looks)}{choice("leftColor", LEFT[0], COLORS)}{choice("rightColor", RIGHT[0], COLORS)}
    </UserConfigurations>
    <Scene backgroundColor="#FF000000">
        <Group name="ground" {ALL}>
            <Variant mode="AMBIENT" target="alpha" value="0" />
            {sheet(GROUND)}
        </Group>
{side(1, "left", 196, 336, 82, 8, LEFT[1])}\
{side(2, "right", 164, 24, 398, -8, RIGHT[1])}\
{clock("hour", "minute", INK, INK, ambient=False)}
        <!-- Always on: only the time, thin and dim. -->\
{clock("hour", "hour", "#FF7C8691", "#FFB4BDC7", ambient=True)}
        <Group name="messages" x="180" y="366" width="120" height="114">
            <Variant mode="AMBIENT" target="alpha" value="0" />
            <Launch target="app.duetwatch/app.duetwatch.wear.MessagesActivity" />
            <ScreenReader stringId="messages" />
            <PartDraw x="18" y="11" width="84" height="84">
                <Ellipse x="0" y="0" width="84" height="84"><Fill color="#FFD97757" /></Ellipse>
            </PartDraw>
            <PartImage x="39" y="33" width="42" height="42">
                <Image resource="ic_messages" />
            </PartImage>
        </Group>
    </Scene>
</WatchFace>
"""


def fonts(outfit):
    """Digits have the same space on both sides, so that a pair stands in the middle. The watch does not kern.

    A watch keeps fonts by name, even when the face is removed: give a new cut a new name.
    """
    from fontTools import subset
    from fontTools.ttLib import TTFont
    from fontTools.varLib.instancer import instantiateVariableFont
    digits = "0123456789"
    # What short texts are made of; the watch draws anything else in its own font.
    plain = "".join(map(chr, range(0x20, 0x7F))) + "°–−…"
    for name, weight, space, space_of_1, text in (("hour", 250, 30, 45, digits), ("minute", 600, 16, 28, digits), ("value", 500, 22, 30, plain)):
        font = instantiateVariableFont(TTFont(outfit), {"wght": weight})
        cut = subset.Subsetter(subset.Options(layout_features=[], hinting=False, notdef_outline=True))
        cut.populate(text=text)
        cut.subset(font)
        glyphs = font["glyf"]
        for char, glyph in font.getBestCmap().items():
            shape = glyphs[glyph]
            if chr(char) in digits:
                side = space_of_1 if char == ord("1") else space
                shape.coordinates.translate((side - shape.xMin, 0))
                shape.recalcBounds(glyphs)
                font["hmtx"][glyph] = (shape.xMax + side, side)
            elif chr(char) == "%":  # smaller than the number it follows
                shape.coordinates.scale((0.7, 0.7))
                shape.coordinates.toInt()
                shape.recalcBounds(glyphs)
                font["hmtx"][glyph] = (round(font["hmtx"][glyph][0] * 0.7), shape.xMin)
        font.save(RES / f"font/{name}.ttf")


if sys.argv[1:2] == ["fonts"]:
    fonts(sys.argv[2])
(RES / "raw/watchface.xml").write_text(face(), encoding="utf-8", newline="\n")
