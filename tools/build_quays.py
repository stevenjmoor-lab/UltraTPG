#!/usr/bin/env python3
"""
Quais physiques de chaque arrêt TPG, avec la lettre de quai (A, B, …) que donne l'API.

L'app affiche « quai E » pour chaque départ, mais ne savait pas OÙ est le quai E.
Sources (open data TPG + transport.opendata.ch) :
  1. jeu « arrets » : chaque quai physique (RIVE01, RIVE04…) et ses coordonnées ;
  2. jeu « montees-mensuelles-par-arret-par-ligne » : les lignes qui partent de chaque quai ;
  3. le tableau des départs de chaque arrêt : la lettre de quai et l'arrêt SUIVANT de chaque bus.
Pour chaque lettre, on choisit le quai qui (a) est desservi par ses lignes,
(b) est à droite du sens de marche vers l'arrêt suivant (on roule à droite),
(c) est du côté de l'arrêt suivant. Puis chaque lettre reçoit un quai différent.

Sortie : app/src/main/assets/tpg_quays.json
  {"id_arrêt": [[lat, lon, "A|B"], ...]}   ("" = lettre inconnue)

Usage : python3 tools/build_quays.py   (≈ 10 min : un appel par arrêt, en douceur)
"""
import json, math, os, subprocess, sys, time
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "app/src/main/assets/tpg_quays.json")
CACHE = os.environ.get("QUAY_CACHE", "/tmp/gebus-quays")
TPG = "https://opendata.tpg.ch/api/explore/v2.1/catalog/datasets"
BOARD = ("https://transport.opendata.ch/v1/stationboard?id={id}&limit=80"
         "&fields[]=stationboard/number&fields[]=stationboard/stop/platform"
         "&fields[]=stationboard/passList/station/coordinate")


def fetch(url, name):
    path = os.path.join(CACHE, name)
    if not os.path.exists(path):
        data = subprocess.run(["curl", "-sfL", "-m", "120", "-A", "Gebus-build/1.0", url],
                              check=True, capture_output=True).stdout
        open(path, "wb").write(data)
        time.sleep(0.4)  # services gratuits : on y va doucement
    return json.load(open(path))


def xy(p, c):
    """(lat, lon) → mètres (est, nord) autour de c."""
    return ((p[1] - c[1]) * 111320 * math.cos(math.radians(c[0])), (p[0] - c[0]) * 111320)


def clamp(v):
    return max(-1.0, min(1.0, v))


def main():
    os.makedirs(CACHE, exist_ok=True)
    arrets = fetch(f"{TPG}/arrets/exports/json", "arrets.json")
    rides = fetch(f"{TPG}/montees-mensuelles-par-arret-par-ligne/exports/json"
                  "?select=ligne,arret_code_long,nb_de_montees&where=mois%3E%3Ddate%272026-09-01%27",
                  "lignes_quais.json")
    lines_of = defaultdict(set)
    for r in rides:
        if (r.get("nb_de_montees") or 0) > 0:
            lines_of[r["arret_code_long"]].add(str(r["ligne"]))

    # Quais par arrêt : actifs, ou au moins une montée récente.
    quays = defaultdict(dict)
    for a in arrets:
        code, c, did = a.get("arretcodelong"), a.get("coordonnees"), a.get("codedidoc")
        if not (code and c and did) or (a.get("actif") != "Y" and code not in lines_of):
            continue
        quays[str(did)][code] = (c["lat"], c["lon"])

    out, stats = {}, defaultdict(int)
    ids = sorted(quays)
    for i, sid in enumerate(ids):
        qs = quays[sid]
        if len(qs) == 1:
            (lat, lon), = qs.values()
            out[sid] = [[round(lat, 6), round(lon, 6), ""]]
            continue
        try:
            board = fetch(BOARD.format(id=sid), f"board_{sid}.json").get("stationboard") or []
        except subprocess.CalledProcessError:
            board = []
            stats["sans tableau"] += 1
        center = (sum(p[0] for p in qs.values()) / len(qs), sum(p[1] for p in qs.values()) / len(qs))
        deps = defaultdict(list)  # lettre → [(ligne, arrêt suivant)]
        for j in board:
            plat = ((j.get("stop") or {}).get("platform") or "").strip()
            pl = j.get("passList") or []
            nxt = (pl[1].get("station") or {}).get("coordinate") if len(pl) > 1 else None
            if plat and nxt and nxt.get("x"):
                deps[plat].append((str(j.get("number") or ""), (nxt["x"], nxt["y"])))

        # Lignes connues sur l'arrêt : une ligne absente des données de fréquentation
        # (nuit, réseau français…) ne dit rien sur le quai, on ne la compte pas.
        stop_lines = set().union(*(lines_of.get(c, set()) for c in qs))
        scores = []
        for plat, ds in deps.items():
            for code, q in qs.items():
                s = 0.0
                for line, n in ds:
                    # Une ligne ne départage les quais que si elle ne part pas de tous :
                    # aux arrêts face à face, la même ligne part des deux côtés (un par sens).
                    on = [c for c in qs if line in lines_of.get(c, set())]
                    pair = len(qs) == 2
                    known = lines_of.get(code)
                    if pair:
                        if line in stop_lines and 0 < len(on) < len(qs):
                            s += 3 if code in on else -3
                    elif known and line in stop_lines:
                        s += 3 if line in known else -3
                    hx, hy = xy(n, center)
                    hl = math.hypot(hx, hy) or 1
                    vx, vy = xy(q, center)
                    side = (hx * vy - hy * vx) / hl  # < 0 : à droite du sens de marche
                    dq = math.hypot(*xy(q, n))
                    dmean = sum(math.hypot(*xy(o, n)) for o in qs.values()) / len(qs)
                    if pair:
                        # Deux quais face à face : on roule à droite, c'est le critère principal ;
                        # un peu de poids pour le côté de l'arrêt suivant (quais décalés le long de la rue).
                        s += 2 * clamp(-side / 6) + 0.3 * clamp((dmean - dq) / 40)
                    else:
                        # Pôles (3 quais ou plus) : réglage d'origine, vérifié sur le terrain.
                        s += clamp(-side / 8) + clamp((dmean - dq) / 40)
                scores.append((s / len(ds), plat, code))
        scores.sort(reverse=True)
        letters = defaultdict(list)
        used_p, used_q = set(), set()
        for s, plat, code in scores:  # un quai par lettre, le meilleur d'abord
            if plat not in used_p and code not in used_q:
                used_p.add(plat); used_q.add(code); letters[code].append(plat)
        for s, plat, code in scores:  # plus de lettres que de quais : on partage
            if plat not in used_p:
                used_p.add(plat); letters[code].append(plat)
        # contrôle : part des départs dont la ligne part bien du quai choisi
        quay_of = {p: c for c, ps in letters.items() for p in ps}
        for plat, ds in deps.items():
            for line, _ in ds:
                if lines_of.get(quay_of[plat]) and line in stop_lines:
                    stats["ok" if line in lines_of[quay_of[plat]] else "ligne absente du quai"] += 1
        out[sid] = [[round(q[0], 6), round(q[1], 6), "|".join(sorted(letters.get(code, [])))] for code, q in sorted(qs.items())]
        if i % 50 == 0:
            print(f"  {i}/{len(ids)} arrêts", file=sys.stderr)

    total = sum(len(v) for v in out.values())
    lettered = sum(1 for v in out.values() for q in v if q[2])
    print(f"{len(out)} arrêts, {total} quais dont {lettered} avec lettre ; contrôle lignes : {dict(stats)}", file=sys.stderr)
    json.dump(dict(sorted(out.items())), open(OUT, "w", encoding="utf-8"), separators=(",", ":"), ensure_ascii=False)


if __name__ == "__main__":
    main()
