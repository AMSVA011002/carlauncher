#!/usr/bin/env python3
"""Extract the OpenFreeMap Liberty / Dark palette used by the Android Canvas map."""
import argparse
import colorsys
import json
import pathlib
import re


STYLES = {
    'day': ('background', 'landuse_residential', 'landcover_wood', 'park', 'water', 'building',
            'waterway_river', 'road_path_pedestrian', 'road_minor', 'road_secondary_tertiary',
            'road_trunk_primary', 'road_motorway', 'road_minor_casing', 'road_motorway_casing'),
    'night': ('background', 'landuse_residential', 'landcover_wood', 'landuse_park', 'water', 'building',
              'waterway', 'highway_path', 'highway_minor', 'highway_major_subtle', 'highway_major_subtle',
              'highway_major_casing', 'highway_major_casing', 'highway_motorway_casing'),
}
KEYS = ('ground', 'urban', 'wood', 'park', 'water', 'building', 'river', 'path', 'local',
        'regional', 'primary', 'motorway', 'casing', 'major_casing')


def rgb(paint, ground):
    if isinstance(paint, list) and paint[:3] == ['interpolate', ['linear'], ['zoom']]:
        # Freeze zoom-dependent palette colors at their most detailed stop; Canvas manages widths.
        return rgb(paint[-1], ground)
    if re.fullmatch(r'#[\da-fA-F]{3}', paint):
        paint = '#' + ''.join(ch * 2 for ch in paint[1:])
    if re.fullmatch(r'#[\da-fA-F]{6}', paint):
        return tuple(int(paint[i:i+2], 16) for i in (1, 3, 5))
    match = re.fullmatch(r'(rgb|hsl)a?\(([^)]+)\)', paint)
    if not match:
        raise ValueError(f'Unsupported style color {paint!r}')
    values = [float(v.strip().rstrip('%')) for v in match[2].split(',')]
    if match[1] == 'hsl':
        r, g, b = (v * 255 for v in colorsys.hls_to_rgb(values[0] / 360, values[2] / 100, values[1] / 100))
    else:
        r, g, b = values[:3]
    alpha = values[3] if len(values) == 4 else 1
    return tuple(round(v * alpha + bg * (1 - alpha)) for v, bg in zip((r, g, b), ground))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('liberty', type=pathlib.Path)
    parser.add_argument('dark', type=pathlib.Path)
    parser.add_argument('revision')
    args = parser.parse_args()
    if not re.fullmatch(r'[\da-f]{40}', args.revision):
        parser.error('Use the upstream Git commit SHA.')
    print('# OpenFreeMap Liberty and Dark, adapted for the Vezel Canvas basemap.')
    print(f'# https://github.com/hyperknot/openfreemap-styles/tree/{args.revision}/styles')
    print('# See openfreemap-notices.txt for upstream licenses and attribution.')
    for mode, path in zip(STYLES, (args.liberty, args.dark)):
        layers = {layer['id']: layer for layer in json.loads(path.read_text())['layers']}
        ground = (0, 0, 0)
        for key, name in zip(KEYS, STYLES[mode]):
            layer = layers[name]
            color = rgb(layer['paint'][layer['type'] + '-color'], ground)
            if key == 'ground':
                ground = color
            if mode == 'night' and key in {'local', 'regional', 'primary', 'motorway'}:
                # A small contrast lift for a dim/low-contrast head-unit display.
                lift = {'local': 18, 'regional': 27, 'primary': 38, 'motorway': 56}[key]
                color = tuple(min(255, c + lift) for c in color)
            print(f'{mode}.{key}=#{bytes(color).hex()}')


if __name__ == '__main__':
    main()
