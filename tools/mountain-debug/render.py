#!/usr/bin/env python3
"""Render mountain GameTest JSON snapshots without loading Minecraft or Java AWT.

The GameTests write deterministic world-coordinate data to build/mountain-views.  This
script is deliberately standalone and uses only the Python standard library, so it can
be run through `gradlew renderMountainDebug` whenever a visual check is needed.
"""

from __future__ import annotations

import argparse
import gzip
import json
import math
import struct
import zlib
from pathlib import Path


Color = tuple[int, int, int]


def clamp(value: int) -> int:
    return max(0, min(255, int(value)))


class Canvas:
    def __init__(self, width: int, height: int, background: Color = (28, 32, 38)) -> None:
        self.width = max(1, width)
        self.height = max(1, height)
        self.pixels = bytearray(background * (self.width * self.height))

    def set(self, x: int, y: int, color: Color) -> None:
        if 0 <= x < self.width and 0 <= y < self.height:
            index = (y * self.width + x) * 3
            self.pixels[index:index + 3] = bytes((clamp(color[0]), clamp(color[1]), clamp(color[2])))

    def rect(self, x0: int, y0: int, x1: int, y1: int, color: Color, fill: bool = True) -> None:
        x0, x1 = sorted((x0, x1))
        y0, y1 = sorted((y0, y1))
        if fill:
            for y in range(y0, y1 + 1):
                for x in range(x0, x1 + 1):
                    self.set(x, y, color)
        else:
            for x in range(x0, x1 + 1):
                self.set(x, y0, color)
                self.set(x, y1, color)
            for y in range(y0, y1 + 1):
                self.set(x0, y, color)
                self.set(x1, y, color)

    def line(self, a: tuple[int, int], b: tuple[int, int], color: Color, width: int = 1) -> None:
        x0, y0 = a
        x1, y1 = b
        dx = abs(x1 - x0)
        sx = 1 if x0 < x1 else -1
        dy = -abs(y1 - y0)
        sy = 1 if y0 < y1 else -1
        error = dx + dy
        while True:
            radius = max(0, width // 2)
            self.rect(x0 - radius, y0 - radius, x0 + radius, y0 + radius, color)
            if x0 == x1 and y0 == y1:
                break
            twice = 2 * error
            if twice >= dy:
                error += dy
                x0 += sx
            if twice <= dx:
                error += dx
                y0 += sy

    def circle(self, x: int, y: int, radius: int, color: Color, fill: bool = True) -> None:
        radius = max(1, radius)
        for dz in range(-radius, radius + 1):
            for dx in range(-radius, radius + 1):
                distance = dx * dx + dz * dz
                if (fill and distance <= radius * radius) or (not fill and radius * radius - radius <= distance <= radius * radius + radius):
                    self.set(x + dx, y + dz, color)

    def save(self, path: Path) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)

        def chunk(kind: bytes, payload: bytes) -> bytes:
            return struct.pack('>I', len(payload)) + kind + payload + struct.pack('>I', zlib.crc32(kind + payload) & 0xffffffff)

        rows = b''.join(b'\x00' + self.pixels[y * self.width * 3:(y + 1) * self.width * 3]
                        for y in range(self.height))
        png = b'\x89PNG\r\n\x1a\n'
        png += chunk(b'IHDR', struct.pack('>IIBBBBB', self.width, self.height, 8, 2, 0, 0, 0))
        png += chunk(b'IDAT', zlib.compress(rows, 9))
        png += chunk(b'IEND', b'')
        path.write_bytes(png)


class Grid:
    def __init__(self, data: dict, scale: int) -> None:
        self.origin_x, self.origin_z = data['origin']
        self.cell = int(data.get('cell', 4))
        self.height = data['height']
        self.water = data['water']
        self.scale = scale
        self.width = len(self.height[0]) if self.height else 1
        self.depth = len(self.height)
        self.canvas = Canvas(self.width * scale, self.depth * scale)
        clearable = {(p[0], p[1]) for p in data.get('clearable', [])}
        values = [value for row in self.height for value in row]
        low, high = min(values), max(values)
        for z, row in enumerate(self.height):
            for x, y in enumerate(row):
                altitude = (y - low) / max(1, high - low)
                previous = self.height[max(0, z - 1)][max(0, x - 1)]
                relief = max(-0.22, min(0.22, (y - previous) / 30.0))
                gray = int(max(0.09, min(0.94, 0.15 + 0.67 * altitude + relief)) * 255)
                wx, wz = self.world(x, z)
                if self.water[z][x] > y:
                    color = (32, 72, 108)
                elif (wx, wz) in clearable:
                    color = (112 + gray // 3, 46 + gray // 4, 139 + gray // 4)
                else:
                    color = (gray, gray, gray)
                self.canvas.rect(x * scale, z * scale, x * scale + scale - 1, z * scale + scale - 1, color)

    def world(self, x: int, z: int) -> tuple[int, int]:
        return self.origin_x + x * self.cell, self.origin_z + z * self.cell

    def pixel(self, x: int, z: int) -> tuple[int, int]:
        return (round((x - self.origin_x) / self.cell * self.scale),
                round((z - self.origin_z) / self.cell * self.scale))


def load(path: Path) -> dict:
    with gzip.open(path, 'rt', encoding='utf-8') as stream:
        return json.load(stream)


def terrain_grid(snapshot: dict, scale: int) -> Grid | None:
    data = snapshot.get('data', {})
    if 'height' not in data or 'water' not in data:
        return None
    return Grid(data, scale)


def color_for_grade(grade: str) -> Color:
    return {'MAIN': (58, 157, 255), 'BRANCH': (130, 230, 96), 'TRAIL': (255, 219, 87)}.get(grade, (255, 255, 255))


def overlay_phases(canvas: Canvas, grid: Grid, data: dict) -> None:
    for peak in data.get('peaks', []):
        x, _, z = peak['pos']
        px, pz = grid.pixel(x, z)
        if peak.get('selected'):
            radius = max(2, round(peak.get('radius', 8) / grid.cell * grid.scale))
            canvas.circle(px, pz, radius, (240, 59, 73), False)
            canvas.circle(px, pz, 2, (240, 59, 73), True)
        else:
            canvas.circle(px, pz, 1, (210, 210, 210), True)
    for edge in data.get('edges', []):
        points = edge.get('guide', [])
        for first, second in zip(points, points[1:]):
            canvas.line(grid.pixel(first[0], first[2]), grid.pixel(second[0], second[2]), color_for_grade(edge.get('grade', 'TRAIL')), 2)
    for route in data.get('routes', []):
        points = route.get('path', [])
        for first, second in zip(points, points[1:]):
            layer = second[3]
            color = {'GROUND': color_for_grade(route.get('grade', 'TRAIL')), 'BRIDGE': (70, 220, 240), 'TUNNEL': (226, 82, 252)}.get(layer, (255, 255, 255))
            canvas.line(grid.pixel(first[0], first[2]), grid.pixel(second[0], second[2]), color, 1)
    for facility in data.get('facilities', []):
        x, _, z = facility['node']['pos']
        canvas.circle(*grid.pixel(x, z), 2, (255, 153, 51), True)
    for site in data.get('sites', []):
        building = site.get('building')
        if building:
            box = building['bounds']
            canvas.rect(*grid.pixel(box[0], box[2]), *grid.pixel(box[3], box[5]), (255, 180, 70), False)


def overlay_columns(canvas: Canvas, grid: Grid, data: dict, road: bool) -> None:
    colors = {
        'PATH': (126, 160, 175), 'PAVING': (82, 157, 255), 'PLAZA': (205, 179, 119), 'INFILL': (122, 236, 159),
        'DECK': (70, 220, 240), 'WALKWAY': (255, 157, 81), 'RAIL': (70, 220, 240), 'PIER': (70, 220, 240),
        'LINING': (226, 82, 252), 'LANDSCAPE': (74, 170, 102), 'COURTYARD': (173, 179, 192),
        'COURTYARD_RAIL': (132, 54, 51), 'TERRACE': (117, 135, 112), 'FIT_CUT': (177, 112, 72),
    }
    # In plan view, display the floor over its buried footings and clearance columns.
    order = {'PATH': 1, 'PAVING': 1, 'INFILL': 1, 'DECK': 2, 'WALKWAY': 2, 'RAIL': 2, 'PLAZA': 3}
    for material in sorted(data, key=lambda kind: order.get(kind, 0) if road else 0):
        runs = data[material]
        color = colors.get(material, (165, 177, 152))
        for x, z, _low, _high in runs:
            canvas.circle(*grid.pixel(x, z), 1 if road else 2, color, True)


def render_snapshot(path: Path, output: Path, scale: int) -> None:
    snapshot = load(path)
    data = snapshot.get('data', {})
    if 'paved' in data and 'surface' in data:
        surface = data['surface']
        min_x, min_y, min_z = [min(p[axis] for p in surface) for axis in range(3)]
        max_x, max_y, max_z = [max(p[axis] for p in surface) for axis in range(3)]
        cell = max(12, scale * 6)
        canvas = Canvas((max_x - min_x + 1) * cell, (max_z - min_z + 1) * cell)
        for x, y, z in surface:
            shade = int((y - min_y) * 84 / max(1, max_y - min_y))
            px, pz = (x - min_x) * cell, (z - min_z) * cell
            canvas.rect(px, pz, px + cell - 1, pz + cell - 1, (98 + shade, 63 + shade, 44 + shade), True)
        for x, _y, z in data['paved']:
            px, pz = (x - min_x) * cell, (z - min_z) * cell
            canvas.rect(px + 1, pz + 1, px + cell - 2, pz + cell - 2, (139, 199, 222), True)
        for x, _y, z in data['guide']:
            canvas.circle((x - min_x) * cell + cell // 2, (z - min_z) * cell + cell // 2, 2, (250, 207, 100), True)
        canvas.save(output / (path.stem.removesuffix('.json') + '.png'))
        return
    grid_snapshot = None
    use_campus_canvas = 'buildings' in data
    if path.name == 'fixture-phases.json.gz':
        candidate = path.with_name('fixture-grid.json.gz')
        if candidate.exists():
            grid_snapshot = load(candidate)
    elif path.name.endswith('.json.gz') and path.name != 'fixture-grid.json.gz':
        candidate = path.with_name('fixture-grid.json.gz')
        if candidate.exists():
            grid_snapshot = load(candidate)
    grid = None if use_campus_canvas else (terrain_grid(grid_snapshot, scale) if grid_snapshot else terrain_grid(snapshot, scale))
    if grid is None:
        bounds = data.get('bounds', [0, 0, 0, 128, 64, 128])
        scale_world = max(1, scale // 2)
        width = max(1, (bounds[3] - bounds[0] + 1) * scale_world)
        height = max(1, (bounds[5] - bounds[2] + 1) * scale_world)
        canvas = Canvas(width, height)

        def pixel(x: int, z: int) -> tuple[int, int]:
            return ((x - bounds[0]) * scale_world, (z - bounds[2]) * scale_world)
    else:
        canvas = grid.canvas
        pixel = grid.pixel

    if grid is not None:
        if 'peaks' in data or 'routes' in data:
            overlay_phases(canvas, grid, data)
        if isinstance(data, dict) and data and all(isinstance(value, list) for value in data.values()):
            overlay_columns(canvas, grid, data, 'road' in path.name)
    else:
        for building in data.get('buildings', []):
            box = building['bounds']
            canvas.rect(*pixel(box[0], box[2]), *pixel(box[3], box[5]), (240, 150, 60) if not building.get('gate') else (240, 59, 73), False)
        for tree in data.get('trees', []):
            canvas.circle(*pixel(tree['pos'][0], tree['pos'][2]), 2, (74, 170, 102), True)
        columns = data.get('columns', {})
        surfaces = {'DECK': (70, 220, 240), 'WALKWAY': (255, 157, 81), 'PLAZA': (205, 179, 119)}
        for material in sorted(columns, key=lambda kind: kind in surfaces):
            runs = columns[material]
            for x, z, _low, _high in runs:
                canvas.circle(*pixel(x, z), 1, surfaces.get(material, (82, 157, 255)), True)
    canvas.save(output / (path.stem.removesuffix('.json') + '.png'))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--input', type=Path, default=Path('build/mountain-views'))
    parser.add_argument('--output', type=Path, default=Path('build/mountain-views/rendered'))
    parser.add_argument('--scale', type=int, default=2)
    args = parser.parse_args()
    files = sorted(args.input.glob('*.json.gz'))
    if not files:
        raise SystemExit(f'No *.json.gz snapshots found in {args.input}')
    for path in files:
        render_snapshot(path, args.output, max(1, args.scale))
        print(f'rendered {path.name}')


if __name__ == '__main__':
    main()
