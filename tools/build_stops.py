#!/usr/bin/env python3
"""Construit app/src/main/assets/tpg_stops.json depuis l'open data TPG (jeu « arrets »).

Usage : python3 tools/build_stops.py arrets.json
(télécharger : https://opendata.tpg.ch/api/explore/v2.1/catalog/datasets/arrets/exports/json)

Regroupe les quais actifs par code DiDok (= l'id d'arrêt de transport.opendata.ch)
et garde le point moyen de chaque arrêt.
"""
import json, sys, collections, pathlib

def title(commune: str) -> str:
    small = {"de", "du", "des", "la", "le", "les", "sur", "sous", "en", "d", "l"}
    out = []
    for i, w in enumerate(commune.lower().replace("-", " - ").split()):
        if w == "-":
            out.append("-")
        else:
            out.append(w if (i > 0 and w in small) else w[:1].upper() + w[1:])
    return " ".join(out).replace(" - ", "-")

rows = json.load(open(sys.argv[1], encoding="utf-8"))
groups = collections.defaultdict(list)
names = {}
for r in rows:
    c, code = r.get("coordonnees"), r.get("codedidoc")
    if r.get("actif") != "Y" or not c or not code:
        continue
    groups[str(code)].append((c["lat"], c["lon"]))
    commune, nom = title(r["commune"] or ""), (r["nomarret"] or "").strip()
    # « Bernex » + « Bernex, Chèvres » → « Bernex, Chèvres » (pas de doublon)
    names[str(code)] = nom if nom.lower().startswith(commune.lower() + ",") else f"{commune}, {nom}".strip(", ")

stops = []
for code, pts in groups.items():
    lat = sum(p[0] for p in pts) / len(pts)
    lon = sum(p[1] for p in pts) / len(pts)
    stops.append([code, names[code], round(lat, 6), round(lon, 6)])
stops.sort(key=lambda s: s[1])

out = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/tpg_stops.json"
out.write_text(json.dumps(stops, ensure_ascii=False, separators=(",", ":")), encoding="utf-8")
print(f"{len(stops)} arrêts → {out} ({out.stat().st_size // 1024} Ko)")
