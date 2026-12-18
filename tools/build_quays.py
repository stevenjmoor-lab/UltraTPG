#!/usr/bin/env python3
"""
Positions des quais (bus_stop / tram_stop) d'OpenStreetMap pour chaque arrêt TPG.

Les données TPG n'ont qu'un point par arrêt (au centre) ; OpenStreetMap a chaque quai.
On lit les tuiles vectorielles OpenFreeMap (z14, celles qui contiennent un arrêt TPG),
on rattache chaque quai à l'arrêt TPG du même nom le plus proche (< 400 m),
et on écrit app/src/main/assets/tpg_quays.json : {"id_arrêt": [[lat, lon], ...]}.

Données © contributeurs OpenStreetMap (ODbL).
Usage : pip install mapbox-vector-tile && python3 tools/build_quays.py
"""
import gzip, json, math, os, re, subprocess, sys, time, unicodedata
from collections import defaultdict

import mapbox_vector_tile as mvt

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
STOPS = os.path.join(ROOT, "app/src/main/assets/tpg_stops.json")
OUT = os.path.join(ROOT, "app/src/main/assets/tpg_quays.json")
CACHE = os.environ.get("TILE_CACHE", "/tmp/gebus-tiles")
Z = 14
MAX_M = 400


def curl(url):
    return subprocess.run(["curl", "-sfL", "-m", "30", url], check=True, capture_output=True).stdout


def tile_of(lat, lon):
    n = 2 ** Z
    x = int((lon + 180) / 360 * n)
    y = int((1 - math.log(math.tan(math.radians(lat)) + 1 / math.cos(math.radians(lat))) / math.pi) / 2 * n)
    return x, y


def to_latlon(x, y, px, py, ext):
    n = 2 ** Z
    lon = (x + px / ext) / n * 360 - 180
    yy = y + (1 - py / ext)  # mapbox_vector_tile : origine en bas
    lat = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * yy / n))))
    return lat, lon


def dist_m(a, b):
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))


def norm(s):
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def short(name):
    """« Bernex, Bernex-Mairie » → « mairie » ; « Genève, Rive » → « rive »."""
    city, _, rest = name.partition(", ")
    rest = rest or city
    c, r = norm(city), norm(rest)
    if r.startswith(c + " ") and len(r) > len(c) + 1:
        r = r[len(c) + 1:]
    return r


def same_name(osm, tpg):
    o, full, s = norm(osm), norm(tpg.replace(",", " ")), short(tpg)
    if not o:
        return False
    if o in (s, full) or o == norm(tpg.partition(", ")[2]):
        return True
    # « Genève-Plage » / « Genève Plage », « Rive » / « Genève, Rive »…
    return o.endswith(" " + s) or s.endswith(" " + o) or o.replace(" ", "") == s.replace(" ", "")


def main():
    stops = json.load(open(STOPS))
    tj = json.loads(curl("https://tiles.openfreemap.org/planet"))
    url = tj["tiles"][0]
    tiles = sorted({tile_of(s[2], s[3]) for s in stops})
    print(f"{len(stops)} arrêts, {len(tiles)} tuiles z{Z}", file=sys.stderr)
    os.makedirs(CACHE, exist_ok=True)

    quays = []  # (lat, lon, name, subclass)
    for i, (x, y) in enumerate(tiles):
        path = os.path.join(CACHE, f"{Z}_{x}_{y}.pbf")
        if not os.path.exists(path):
            open(path, "wb").write(curl(url.format(z=Z, x=x, y=y)))
            time.sleep(0.2)  # service gratuit : on y va doucement
        data = open(path, "rb").read()
        if data[:2] == b"\x1f\x8b":
            data = gzip.decompress(data)
        layer = mvt.decode(data).get("poi")
        if not layer:
            continue
        for f in layer["features"]:
            p = f["properties"]
            if (p.get("class"), p.get("subclass")) not in (("bus", "bus_stop"), ("railway", "tram_stop")):
                continue
            if f["geometry"]["type"] != "Point" or not p.get("name"):
                continue
            lat, lon = to_latlon(x, y, *f["geometry"]["coordinates"], layer["extent"])
            quays.append((lat, lon, p["name"], p["subclass"]))
        if i % 25 == 0:
            print(f"  {i}/{len(tiles)} tuiles, {len(quays)} quais", file=sys.stderr)

    out = defaultdict(list)
    unmatched = 0
    for lat, lon, name, _ in quays:
        best = None
        for s in stops:
            d = dist_m((lat, lon), (s[2], s[3]))
            if d <= MAX_M and same_name(name, s[1]) and (best is None or d < best[0]):
                best = (d, s[0])
        if best is None:
            unmatched += 1
            continue
        pt = [round(lat, 6), round(lon, 6)]
        # un quai bus et tram au même endroit : un seul point
        if all(dist_m(pt, q) > 3 for q in out[best[1]]):
            out[best[1]].append(pt)

    covered = len(out)
    total = sum(len(v) for v in out.values())
    print(f"{len(quays)} quais OSM, {total} rattachés à {covered}/{len(stops)} arrêts, {unmatched} sans arrêt TPG", file=sys.stderr)
    json.dump(dict(sorted(out.items())), open(OUT, "w"), separators=(",", ":"))


if __name__ == "__main__":
    main()
