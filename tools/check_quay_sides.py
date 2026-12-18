#!/usr/bin/env python3
"""Contrôle : aux arrêts à 2 quais face à face, chaque bus est-il sur le quai à droite de son sens de marche ?
À lancer après tools/build_quays.py (même cache).  Usage : python3 tools/check_quay_sides.py"""
import json,math,os,collections,sys
C=os.environ.get('QUAY_CACHE', '/tmp/gebus-quays')
q=json.load(open(sys.argv[1] if len(sys.argv)>1 else 'app/src/main/assets/tpg_quays.json'))
st={s[0]:s[1] for s in json.load(open('app/src/main/assets/tpg_stops.json'))}
def xy(p,c): return ((p[1]-c[1])*111320*math.cos(math.radians(c[0])),(p[0]-c[0])*111320)
res=collections.Counter(); bad=[]
for sid,v in q.items():
    if len(v)!=2 or not v[0][2] or not v[1][2]: continue
    f=f'{C}/board_{sid}.json'
    if not os.path.exists(f): continue
    c=((v[0][0]+v[1][0])/2,(v[0][1]+v[1][1])/2)
    a=xy(v[0],c)
    if 2*math.hypot(*a)>45: continue  # quais décalés le long de la rue : le côté ne dit rien
    # score >0 : la config actuelle met chaque lettre à droite de son sens de marche
    sc=0;n=0
    for b in json.load(open(f)).get('stationboard',[]):
        L=(b.get('stop') or {}).get('platform'); pl=b.get('passList') or []
        if not L or len(pl)<2: continue
        co=(pl[1].get('station') or {}).get('coordinate') or {}
        if co.get('x') is None: continue
        hx,hy=xy((co['x'],co['y']),c); h=math.hypot(hx,hy) or 1
        # côté du quai 0 par rapport au sens : <0 = à droite
        side0=(hx*a[1]-hy*a[0])/h
        mine0 = L in v[0][2].split('|')
        mine1 = L in v[1][2].split('|')
        if not (mine0 or mine1): continue
        sc += (-side0 if mine0 else side0); n+=1
    if n==0: continue
    verdict='ok' if sc>0 else 'inversé'
    res[verdict]+=1
    if sc<0: bad.append((round(sc/n,1),st.get(sid),sid))
print(dict(res))
for b in sorted(bad)[:25]: print(b)
