"""Generate the three-port plot and offline viewer from the checked-in seed."""
from collections import defaultdict
import gzip
import json
import math
from pathlib import Path
import re

from verify_demo import ROOT, offline

OUT = ROOT / 'docs/assets'
PORTS = {'USLAX': 'Los Angeles / Long Beach', 'USNYC': 'New York / New Jersey', 'USHOU': 'Houston'}
PATTERN = re.compile(r"VALUES \('(US[A-Z]+)', (\d+), '2024-07-01T(\d+):(\d+):(\d+)[^']*'::timestamptz, '[^']*'::timestamptz,\s*([\d.-]+),\s*([\d.-]+),")


def load():
    ports = {key: defaultdict(list) for key in PORTS}
    with gzip.open(ROOT / 'scripts/etl/seed_sample.sql.gz', 'rt') as sql:
        for line in sql:
            if line.startswith('INSERT INTO '):
                table = line.split()[2]
            if not line.startswith('VALUES ') or table != 'ais_positions':
                continue
            code, vessel, h, m, s, lon, lat = PATTERN.match(line).groups()
            sec = (int(h)-12)*3600 + int(m)*60 + int(s)
            ports[code][vessel].append((sec, float(lon), float(lat)))
    result = {}
    for code, tracks in ports.items():
        points = [point for track in tracks.values() for point in track]
        if len(points) != 17500 or not all(0 <= p[0] < 43200 for p in points):
            raise ValueError(code)
        _, xs, ys = zip(*points)
        cx, cy = (max(xs)+min(xs))/2, (max(ys)+min(ys))/2
        k = math.cos(math.radians(cy))
        scale = min(368/((max(xs)-min(xs))*k), 282/(max(ys)-min(ys)))
        lines = [[[t, round(200+(x-cx)*k*scale, 1), round(160-(y-cy)*scale, 1)]
                  for t, x, y in sorted(track)] for track in tracks.values()]
        occupied = {point[0] // 300 for point in points}
        result[code] = dict(name=PORTS[code], tracks=lines, km=round(5*scale/111.2, 1),
                            gaps=sorted(set(range(144)) - occupied))
    return result


def chart(data):
    parts = ['<svg xmlns="http://www.w3.org/2000/svg" width="1320" height="516" viewBox="0 0 1320 516">',
             '<rect width="1320" height="516" fill="#081625"/>',
             '<g font-family="Helvetica Neue,Arial,sans-serif" fill="#f0f7fc">',
             '<text x="34" y="47" font-size="30" font-weight="700">AtlasTransit</text>',
             '<text x="245" y="45" font-size="17" fill="#a7bdce">12 hours of vessel traffic</text>',
             '<text x="1284" y="45" text-anchor="end" font-size="17" fill="#a7bdce">01 JUL 2024 &#160; / &#160; 12:00–24:00 UTC</text>']
    for i, (code, port) in enumerate(data.items()):
        parts += [f'<g transform="translate({32+i*424} 75)">',
                  '<rect width="408" height="377" rx="10" fill="#10263a"/>',
                  f'<text x="17" y="34" font-size="21" font-weight="600">{port["name"]}</text>',
                  f'<text x="390" y="33" text-anchor="end" font-size="16" fill="#76ebd6">{code}</text>',
                  '<g transform="translate(4 41)">']
        grid = ''.join(f'M{x} 8v304' for x in range(40,400,40))+''.join(f'M8 {y}h384' for y in range(40,320,40))
        parts.append(f'<path d="{grid}" stroke="#1c3850" fill="none"/>')
        paths, dots = [], []
        for track in port['tracks']:
            prev = None
            for t, x, y in track:
                if (prev and t-prev[0] <= 1200
                        and not any(prev[0] // 300 < gap < t // 300 for gap in port['gaps'])):
                    if (x,y) != prev[1:]:
                        paths.append(f'M{prev[1]} {prev[2]}L{x} {y}')
                prev = (t,x,y)
            dots.append(f'M{x} {y}h.01')
        parts += [f'<path d="{"".join(paths)}" fill="none" stroke="#4be4d4" stroke-width="1.25" opacity=".8"/>',
                  f'<path d="{"".join(dots)}" stroke-linecap="round" stroke-width="3.4" stroke="#ffbf68"/>',
                  f'<path d="M14 317h{port["km"]}" stroke="#e8eff7" stroke-width="2"/>',
                  f'<text x="{22+port["km"]}" y="322" fill="#acc5d9" font-size="14">5 km</text>',
                  f'<text x="386" y="322" text-anchor="end" font-size="15" fill="#acc5d9">{len(port["tracks"])} MMSI</text></g></g>']
    parts += ['<path d="M34 485h27" stroke="#4be4d4" stroke-width="3"/>',
              '<text x="72" y="491" font-size="17">Sampled track</text>',
              '<circle cx="240" cy="485" r="4" fill="#ffbf68"/>',
              '<text x="255" y="491" font-size="17">Last report per vessel</text>',
              '<text x="1284" y="491" text-anchor="end" fill="#a7bdce" font-size="16">NOAA / USCG &#160; · &#160; 17,500 AIS reports per port</text></g></svg>']
    return ''.join(parts)


if __name__ == '__main__':
    offline()
    data = load()
    OUT.mkdir(exist_ok=True)
    (OUT / 'ports.svg').write_text(chart(data), encoding='utf-8')
    template = (ROOT / 'scripts/portfolio.template.html').read_text(encoding='utf-8')
    (OUT / 'replay.html').write_text(template.replace('__PORT_DATA__', json.dumps(data, separators=(',', ':'))), encoding='utf-8')
