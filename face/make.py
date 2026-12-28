"""Writes the face, src/main/res/raw/watchface.xml: its ticks are too many to keep by hand.

    python make.py                    after a change here
    python make.py fonts OUTFIT.ttf   also cuts the fonts again, from the variable Outfit (needs fonttools)
"""
import sys
from pathlib import Path

RES = Path(__file__).parent / "src/main/res"
TICKS = 36  # on each side, 4 degrees apart
SOURCES = "app.duetwatch/app.duetwatch.wear.complication"

# How many ticks are lit: the score from 0 to 36, rounded. A source with another range is brought to it.
LIT = ("floor(clamp(([COMPLICATION.RANGED_VALUE_VALUE] - [COMPLICATION.RANGED_VALUE_MIN])"
       " / ([COMPLICATION.RANGED_VALUE_MAX] - [COMPLICATION.RANGED_VALUE_MIN]), 0, 1) * %d + 0.5)" % TICKS)


def look(n):
    """A colour of the look the user picked, in the order of the ColorOptions below."""
    return f"[CONFIGURATION.look.{n}]"


GROUND, UNLIT, INK, SLEEP, ENERGY = map(look, range(5))


def tick(angle, inner, color, width, extra=""):
    """One tick, from 233 off the centre inwards. Drawn upright and then turned: the watch draws a slanted line with jagged edges."""
    height = 233 - inner + 8
    return (f'<PartDraw x="236" y="3" width="8" height="{height}" pivotX="0.5" pivotY="{237 / height:.4f}" angle="{angle}">{extra}'
            f'<Line startX="4" startY="4" endX="4" endY="{height - 4}"><Stroke color="{color}" thickness="{width}" cap="ROUND" /></Line></PartDraw>')


def side(slot, name, first, step, x, color, source):
    """A score: its icon and unlit ticks, always there, and the slot that lights them and takes the taps, even without a score."""
    angles = [first + step * i for i in range(TICKS)]
    last = angles[-1]
    unlit = "\n            ".join(tick(a, 217, UNLIT, 3.6) for a in angles)
    # Brighter towards the last one lit.
    lit = "\n                ".join(
        tick(a, 207, color, 5, f'<Transform target="alpha" value="{LIT} &gt; {i} ? 255 * (0.35 + 0.65 * {i} / clamp({LIT} - 1, 1, {TICKS})) : 0" />')
        for i, a in enumerate(angles))
    return f"""
        <Group name="{name}_off" x="0" y="0" width="480" height="480">
            <Variant mode="AMBIENT" target="alpha" value="0" />
            {unlit}
            <PartImage x="{x - 16}" y="194" width="32" height="32" tintColor="{color}">
                <Image resource="ic_{name}" />
            </PartImage>
        </Group>
        <ComplicationSlot slotId="{slot}" name="{name}" displayName="{name}" supportedTypes="RANGED_VALUE EMPTY"
            x="0" y="0" width="480" height="480">
            <DefaultProviderPolicy
                primaryProvider="{SOURCES}.{source}"
                primaryProviderType="RANGED_VALUE"
                defaultSystemProvider="EMPTY"
                defaultSystemProviderType="EMPTY" />
            <!-- What the slot draws is cut to this shape, and a tap inside it opens the score. -->
            <BoundingArc centerX="240" centerY="240" width="480" height="480" thickness="120"
                startAngle="{min(first, last) - 3}" endAngle="{max(first, last) + 3}" />
            <Variant mode="AMBIENT" target="alpha" value="0" />
            <Complication type="RANGED_VALUE">
                <!-- Takes away the unlit ticks where lit ones come, or they shine through. -->
                <PartDraw x="0" y="0" width="480" height="480" alpha="0">
                    <Transform target="alpha" value="{LIT} &gt; 0 ? 255 : 0" />
                    <Arc centerX="240" centerY="240" width="450" height="450" startAngle="{min(first, last) - 2}" endAngle="{max(first, last) + 2}">
                        <Transform target="{'endAngle' if step > 0 else 'startAngle'}" value="{first} + {step} * ({LIT} - 0.5)" />
                        <Stroke color="{GROUND}" thickness="26" />
                    </Arc>
                </PartDraw>
                {lit}
                <!-- The last one lit is longer. -->
                {tick(first, 194, color, 6.5, f'<Transform target="alpha" value="{LIT} &gt; 0 ? 255 : 0" /><Transform target="angle" value="{first} + {step} * ({LIT} - 1)" />')}
                <PartText x="{x - 50}" y="221" width="100" height="60">
                    <Text align="CENTER" maxLines="1">
                        <Font family="number" size="42" color="{INK}">
                            <Template>%s<Parameter expression="[COMPLICATION.TEXT]" /></Template>
                        </Font>
                    </Text>
                </PartText>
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


def face():
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Written by make.py: change it there. Drawn on 480 x 480. The fonts are cut from Outfit (FONT_LICENSE.txt). -->
<WatchFace width="480" height="480" clipShape="CIRCLE">
    <Metadata key="CLOCK_TYPE" value="DIGITAL" />
    <Metadata key="PREVIEW_TIME" value="10:08:00" />
    <UserConfigurations>
        <!-- Ground, unlit tick, time and scores, sleep, energy. -->
        <ColorConfiguration id="look" displayName="look" defaultValue="black">
            <ColorOption id="black" displayName="look_black" colors="#FF06080B #FF2B313A #FFF5F7F9 #FF9CD0FF #FFFFCF70" />
            <ColorOption id="dark_gray" displayName="look_dark_gray" colors="#FF2A2C2F #FF4C4F54 #FFF5F7F9 #FF9CD0FF #FFFFCF70" />
            <ColorOption id="light_gray" displayName="look_light_gray" colors="#FFDADCDF #FFB0B3B8 #FF1A1C1F #FF1557B0 #FFA85B00" />
            <ColorOption id="slate" displayName="look_slate" colors="#FFA9B5C3 #FF8F9CAC #FF142338 #FF154C9C #FFFFFFFF" />
        </ColorConfiguration>
    </UserConfigurations>
    <Scene backgroundColor="#FF000000">
        <PartDraw x="0" y="0" width="480" height="480">
            <Variant mode="AMBIENT" target="alpha" value="0" />
            <Rectangle x="0" y="0" width="480" height="480"><Fill color="{GROUND}" /></Rectangle>
        </PartDraw>
{side(1, "sleep", 213, 4, 82, SLEEP, "SleepScoreComplicationService")}\
{side(2, "energy", 147, -4, 398, ENERGY, "EnergyScoreComplicationService")}\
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
    """Digits only, with the same space on both sides, so that a pair stands in the middle. The watch does not kern.

    A watch keeps fonts by name, even when the face is removed: give a new cut a new name.
    """
    from fontTools import subset
    from fontTools.ttLib import TTFont
    from fontTools.varLib.instancer import instantiateVariableFont
    for name, weight, space, space_of_1 in (("hour", 250, 30, 45), ("minute", 600, 16, 28), ("number", 500, 22, 30)):
        font = instantiateVariableFont(TTFont(outfit), {"wght": weight})
        cut = subset.Subsetter(subset.Options(layout_features=[], hinting=False, notdef_outline=True))
        cut.populate(text="0123456789")
        cut.subset(font)
        for digit, glyph in font.getBestCmap().items():
            side = space_of_1 if digit == ord("1") else space
            shape = font["glyf"][glyph]
            shape.coordinates.translate((side - shape.xMin, 0))
            shape.recalcBounds(font["glyf"])
            font["hmtx"][glyph] = (shape.xMax + side, side)
        font.save(RES / f"font/{name}.ttf")


if sys.argv[1:2] == ["fonts"]:
    fonts(sys.argv[2])
(RES / "raw/watchface.xml").write_text(face(), encoding="utf-8", newline="\n")
