import json
import pathlib
import struct
import sys

IONICONS = """add add-circle-outline alert-circle arrow-back arrow-redo-outline arrow-undo-outline camera camera-outline
chatbubble-ellipses-outline chatbubble-outline chatbubbles-outline checkbox checkmark checkmark-circle chevron-back
chevron-down chevron-forward close close-circle copy-outline create-outline crop download-outline ellipsis-vertical
folder-open-outline image image-outline images-outline lock-closed-outline lock-open-outline log-out-outline mic pause
pencil pencil-outline people-outline person-add person-add-outline person-circle-outline person-outline
phone-portrait-outline play refresh-outline remove-circle-outline search search-outline send settings-outline
share-outline share-social-outline shield-checkmark-outline shield-outline square-outline swap-horizontal-outline
time-outline trash-outline volume-mute volume-mute-outline""".split()
MATERIAL = "error-outline schedule done-all done".split()


class Font:
    def __init__(self, path):
        self.data = path.read_bytes()
        count = self.read(">H", 4)[0]
        self.tables = {}
        for index in range(count):
            tag, _, offset, _ = self.read(">4sIII", 12 + 16 * index)
            self.tables[tag.decode()] = offset
        self.long_offsets = self.read(">h", self.tables["head"] + 50)[0] == 1
        self.em = self.read(">H", self.tables["head"] + 18)[0]
        self.ascent, self.descent = self.read(">hh", self.tables["hhea"] + 4)
        self.metrics = self.read(">H", self.tables["hhea"] + 34)[0]
        self.glyphs = self.read_cmap()

    def read(self, fmt, offset):
        return struct.unpack_from(fmt, self.data, offset)

    def read_cmap(self):
        base = self.tables["cmap"]
        glyphs = {}
        for index in range(self.read(">H", base + 2)[0]):
            start = base + self.read(">HHI", base + 4 + 8 * index)[2]
            kind = self.read(">H", start)[0]
            if kind == 12:
                for group in range(self.read(">I", start + 12)[0]):
                    first, last, glyph = self.read(">III", start + 16 + 12 * group)
                    for code in range(first, last + 1):
                        glyphs[code] = glyph + code - first
            elif kind == 4:
                size = self.read(">H", start + 6)[0]
                ends, starts = start + 14, start + 16 + size
                deltas, ranges = starts + size, starts + 2 * size
                for at in range(0, size, 2):
                    first, last = self.read(">H", starts + at)[0], self.read(">H", ends + at)[0]
                    delta, shift = self.read(">H", deltas + at)[0], self.read(">H", ranges + at)[0]
                    for code in range(first, min(last, 0xFFFE) + 1):
                        glyph = code
                        if shift:
                            glyph = self.read(">H", ranges + at + shift + 2 * (code - first))[0]
                        if glyph:
                            glyphs[code] = (glyph + delta) & 0xFFFF
        return glyphs

    def advance(self, glyph):
        return self.read(">H", self.tables["hmtx"] + 4 * min(glyph, self.metrics - 1))[0]

    def contours(self, glyph):
        loca = self.tables["loca"]
        if self.long_offsets:
            start, end = self.read(">II", loca + 4 * glyph)
        else:
            start, end = (2 * value for value in self.read(">HH", loca + 2 * glyph))
        if start == end:
            return []
        at = self.tables["glyf"] + start
        count = self.read(">h", at)[0]
        at += 10
        if count < 0:
            return self.composite(at)
        ends = self.read(f">{count}H", at)
        at += 2 * count
        at += 2 + self.read(">H", at)[0]
        flags = []
        while len(flags) <= ends[-1]:
            flag = self.data[at]
            at += 1
            flags.append(flag)
            if flag & 8:
                flags += [flag] * self.data[at]
                at += 1
        axes = []
        for short, same in ((2, 16), (4, 32)):
            value, values = 0, []
            for flag in flags:
                if flag & short:
                    value += self.data[at] if flag & same else -self.data[at]
                    at += 1
                elif not flag & same:
                    value += self.read(">h", at)[0]
                    at += 2
                values.append(value)
            axes.append(values)
        points = [(x, y, bool(flag & 1)) for x, y, flag in zip(*axes, flags)]
        result, first = [], 0
        for last in ends:
            result.append(points[first:last + 1])
            first = last + 1
        return result

    def composite(self, at):
        result = []
        while True:
            flags, glyph = self.read(">HH", at)
            at += 4
            dx, dy = self.read(">hh" if flags & 1 else ">bb", at)
            at += 4 if flags & 1 else 2
            if flags & (8 | 64 | 128):
                raise ValueError("Escala em glifo composto")
            result += [[(x + dx, y + dy, on) for x, y, on in contour] for contour in self.contours(glyph)]
            if not flags & 32:
                return result


def number(value):
    return f"{value:.1f}".rstrip("0").rstrip(".")


def path_data(font, glyph):
    parts = []
    for contour in font.contours(glyph):
        points = []
        for index, (x, y, on) in enumerate(contour):
            px, py, previous = contour[index - 1]
            if not on and not previous:
                points.append(((x + px) / 2, (y + py) / 2, True))
            points.append((x, y, on))
        start = next(index for index, point in enumerate(points) if point[2])
        points = points[start:] + points[:start + 1]
        flat = lambda point: f"{number(point[0])},{number(font.ascent - point[1])}"
        parts.append("M" + flat(points[0]))
        index = 1
        while index < len(points):
            if points[index][2]:
                parts.append("L" + flat(points[index]))
                index += 1
            else:
                parts.append("Q" + flat(points[index]) + " " + flat(points[index + 1]))
                index += 2
        parts.append("Z")
    return "".join(parts)


def main(fonts, target):
    for family, prefix, names in (("Ionicons", "ic_", IONICONS), ("MaterialIcons", "ic_material_", MATERIAL)):
        font = Font(fonts / "Fonts" / f"{family}.ttf")
        codes = json.loads((fonts / "glyphmaps" / f"{family}.json").read_text())
        for name in names:
            glyph = font.glyphs[codes[name]]
            width, height = font.advance(glyph), font.ascent - font.descent
            scale = 24 / font.em
            (target / f"{prefix}{name.replace('-', '_')}.xml").write_text(
                '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                f'    android:width="{number(width * scale)}dp"\n'
                f'    android:height="{number(height * scale)}dp"\n'
                f'    android:viewportWidth="{width}"\n'
                f'    android:viewportHeight="{height}">\n'
                f'    <path android:fillColor="#FF000000" android:pathData="{path_data(font, glyph)}" />\n'
                "</vector>\n",
            )


main(pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]))
