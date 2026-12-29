"""The bridges built as themselves. Outlines, steps and ways: OpenStreetMap; spans, widths and heights: Wikidata where it has them;
shapes: photographs on Wikimedia Commons, looked at only (docs/bridges.md lists them, and says which bridge no photograph was found for)."""
import math
def on(x0, y0, x1, y1, w0, w1, before=0.0, after=0.0):
    """a bridge along x0,y0 -> x1,y1 with its water between w0 and w1 metres from the first point: middle, angle, a, b"""
    L = math.dist((x0, y0), (x1, y1)); ux, uy = (x1 - x0) / L, (y1 - y0) / L; m = (w0 + w1) / 2
    return dict(x=x0 + ux * m, y=y0 + uy * m, rot=math.degrees(math.atan2(uy, ux))), m + before, L - m + after
def ex(name, way, skew=0.0, lift=0.0, **c):
    at, a, b = on(*way); c.setdefault('a', a); c.setdefault('b', b); return dict(name=name, card=c, skew=skew, lift=lift, **at)
P = (-1493.7, 345.0); TOP = 3.72         # the middle of the Tre Ponti
EXACT = {
    # Riva degli Schiavoni, from San Marco eastwards (the Paglia is part of the Doge's Palace model)
    361: ex('Ponte del Vin', (248.1, -13.4, 264.7, -11.1, 5.2, 12.2), kind='arch', S=7.1, W=8.6, H=2.72, zs=.35, face='istria', para='balusters', landings=1, flat=4.7),
    332: ex('Ponte de la Pietà', (411.1, 4.8, 433.9, 4.6, 5.55, 17.6), kind='arch', S=12.2, W=9.8, H=2.95, zs=.3, face='istria', para='balusters', landings=2, flat=5.3),
    331: ex('Ponte del Sepolcro', (491.3, -2.6, 510.4, -5.3, 4.3, 14.3), kind='arch', S=10.1, W=9.6, H=2.75, zs=.3, face='istria', para='balusters', landings=1, flat=5.4),
    411: ex("Ponte de la Ca' di Dio", (700.6, -50.1, 719.2, -61.5, 4.5, 17.9), kind='arch', S=13.4, W=9.9, H=3.3, zs=.3, face='istria', para='scroll', posts='stone', landings=1),
    381: ex('Ponte San Biasio de le Catene', (802.6, -138.9, 827.9, -158.1, 6.0, 26.2), kind='arch', S=20.3, a=17.4, b=17.4, W=9.6, H=4.35, zs=.35, face='istria', para='gothic', needles=1, arms=1.7, flat=6.2),
    388: ex('Ponte de la Veneta Marina', (916.5, -223.4, 898.5, -211.7, 2.6, 18.8), kind='arch', S=16.3, a=12.4, b=12.4, W=8.9, H=3.7, zs=.3, face='istria', para='panel', relief=1, landings=1, flat=5.0),
    # where the sectioned wooden bridge stood
    29: ex('Ponte dei Lavraneri', (-1692.8, -732.2, -1628.1, -757.3, 0, 69.4), kind='truss', a=35.3, b=35.3, W=3.4, top=4.1, n=6, arched=False, para='rect', mat='woodred', railmat='irondark', end=1.25),
    115: ex('Ponte Longo (Giudecca)', (-798.7, -898.5, -767.8, -912.0, 2.0, 33.0), kind='steelarch', S=30.6, a=21.8, b=22.0, W=4.2, H=3.6, top=4.42, face='brick', para='bars', mat='irongreen', ends=3.75, zs=1.0),
    66: ex('Ponte Papadopoli', (-1507.6, 427.5, -1468.3, 435.2, 10.3, 29.8), kind='arch', S=19.6, W=5.2, H=3.55, zs=.55, face='istria', para='balusters', landings=2, flat=7.0),
    61: ex('Ponte dei Tre Ponti (wood)', (P[0] + 2.2, P[1] - .3, -1466.6, 341.1, .3, 18.9), kind='woodarch', S=18.6, W=4.0, H=3.05, top=TOP, high='a'),
    376: ex('Ponte de Quintavale', (1559.6, -120.3, 1499.4, -143.5, 3.4, 60.0), kind='wooden', a=32.4, W=3.2, top=3.75, spans=[12.2, 13.2, 14.0, 13.2, 12.2]),
    418: dict(name='walkway of the Arsenale gate', x=997.1, y=509.0, rot=-13.85, lift=0.0, skew=0.0, card=dict(kind='truss', a=31.2, b=31.2, W=2.4, top=5.4, end=5.4, n=8, arched=False, piles=False, para='bars')),
    424: ex('walkway in the Arsenale', (961.0, 127.0, 971.3, 159.4, 10.3, 27.3), kind='wooden', a=17.0, W=2.4, top=3.1, spans=[8.5, 17.0, 8.5]),
    432: ex('Ponte San Pietro', (1478, 65.5, 1537.3, 49.2, 3.2, 56.5), kind='truss', a=28.6, b=28.6, W=3.2, top=3.95, n=4, rise=1.0, para='bars', end=1.5),
    815: ex('Ponte Donà', (36.2, 1077.1, 75.2, 1046.2, 16.2, 35.2), kind='arch', S=19.0, a=24.2, b=24.2, W=5.6, H=3.6, zs=.4, face='istria', para='bars', landings=3, flat=6.0),
    836: ex('Ponte Longo o Vivarini (Murano)', (1070.9, 2459.6, 1054.8, 2422.7, 3.1, 39.1), kind='steelarch', S=33.4, a=21.0, b=21.0, W=4.0, H=4.29, top=4.95, face='istria', para='bars', mat='irongreen', ends=3.0, zs=1.0),
    279: ex('Ponte dei Bareteri', (-115.6, 239.8, -104.4, 231.4, 3.2, 10.8), kind='arch', S=7.4, a=6.4, b=6.4, W=13.0, H=2.55, face='istria', para='wall'),
    339: ex('Ponte dei Greci', (427.6, 200.5, 409.4, 197.6, .8, 14.0), kind='arch', S=13.2, a=8.0, b=8.4, W=4.4, H=2.75, zs=.4, face='brick', para='bars'),
    343: ex('Ponte de la Canonica', (113.4, 108.2, 131.6, 109.9, 3.9, 13.4), kind='arch', S=9.88, a=8.0, b=8.0, W=4.5, H=2.9, face='istria', para='balusters', flat=4.0),
    351: ex('Ponte Pasqualigo e Avogadro', (139.4, 282.6, 141.0, 272.2, 2.2, 8.9), kind='arch', S=6.68, a=5.4, b=5.0, W=3.4, H=2.14, face='brick', para='bars'),
    186: ex('Ponte Donà (San Polo)', (-852.8, 484.5, -865.6, 475.8, 3.2, 12.4), kind='arch', S=9.2, a=7.4, b=7.4, W=3.0, H=2.4, face='brick', para='bars'),
    281: ex('bridge (rio de la Tetta)', (56.4, 521.2, 61.2, 535.9, 2.9, 13.4), kind='arch', S=10.6, W=2.9, H=2.6, face='brick', para='bars'),
    372: ex('bridge with a bend, Cannaregio', (-152.4, 611.0, -149.6, 628.5, 2.6, 15.5), kind='arch', S=12.9, W=5.0, H=2.7, face='istria', para='bars'),
    295: ex('Ponte de la Malvasia', (-35.6, 273.6, -26.6, 290.0, 6.2, 15.2), kind='arch', S=9.1, W=2.6, H=2.6, face='brick', para='bars'),
    291: ex('bridge, San Luca', (-252.75, 283.2, -246.4, 290.4, 2.3, 6.0), kind='arch', S=3.9, a=5.2, b=5.2, W=3.8, H=2.2, face='istria', para='wall'),
    280: ex('Ponte dei Miracoli', (-8.0, 596.5, 5.6, 594.2, 3.9, 11.4), kind='arch', S=7.6, a=6.4, b=6.4, W=4.4, H=2.6, face='istria', para='balusters'),
    126: ex('bridge, Dorsoduro', (-1134.2, -173.6, -1126.6, -185.0, .9, 9.8), kind='arch', S=9.0, W=2.6, H=2.6, face='brick', para='bars'),
    130: ex('bridge, Dorsoduro', (-1083.7, -153.2, -1083.2, -166.8, 1.4, 10.3), kind='arch', S=9.0, W=3.7, H=2.6, face='brick', para='bars'),
    228: ex('bridge, Giudecca', (-488.3, -607.0, -470.0, -599.6, 3.3, 15.8), kind='steelarch', S=12.6, W=4.6, H=2.7, top=3.4, face='brick', para='bars'),
    844: ex('bridge at Sacca Serenella', (1241.4, 2903.4, 1264.3, 2916.2, 5.0, 19.5), kind='steelarch', S=14.6, W=2.4, H=2.5, top=3.1, face='brick', para='bars', ends=2.75, zs=1.0),
    244: dict(name='gangway to the light of San Giorgio', x=563.6, y=-521.0, rot=79.3, skew=0.0, lift=0.0, card=dict(kind='truss', a=8.6, b=8.6, W=1.7, top=1.5, end=1.35, n=3, arched=False, para='bars')),
    41: dict(name='walkway on the wall, Giudecca', x=-1607.8, y=-694.7, rot=70.6, skew=0.0, lift=0.0, card=dict(kind='truss', a=9.2, b=9.2, W=1.9, top=1.32, end=1.3, n=3, arched=False, para='bars', mat='wood', railmat='iron')),
}
NEW = [
    ex('Ponte dei Greci (north and south)', (410.6, 187.9, 413.2, 201.6, 3.4, 8.6), kind='arch', S=5.2, a=5.2, b=5.2, W=2.8, H=2.2, face='brick', para='bars'),
    ex('Ponte Pasqualigo e Avogadro (second)', (136.9, 270.4, 132.2, 260.8, 2.2, 7.8), kind='arch', S=5.4, a=4.7, b=4.7, W=3.4, H=2.14, face='brick', para='bars'),
    ex('Ponte dei Dai', (-96.6, 66.2, -88.6, 52.4, 5.0, 10.7), kind='arch', S=5.8, W=4.0, H=2.4, face='istria', para='wall'),
    ex('Ponte de la Compagnia de la Vela', (-5.6, -101.4, 8.4, -96.7, 2.4, 12.4), kind='arch', S=9.7, W=7.2, H=2.6, zs=.4, face='istria', para='balusters'),
    ex('bridge beside Ponte Pasqualigo', (152.0, 288.5, 156.0, 278.8, 2.8, 9.2), kind='arch', S=6.6, a=5.0, b=5.0, W=1.8, H=2.3, face='brick', para='bars'),
    ex('Ponte Giovanelli', (-631.9, 819.5, -626.0, 814.2, 2.3, 6.9), kind='arch', S=4.8, a=3.8, b=3.8, W=2.6, H=2.2, face='brick', para='bars'),
    ex('private bridge, San Giacomo', (-666.6, 498.6, -661.2, 494.1, 1.2, 5.6), kind='girder', S=4.5, a=3.2, b=3.2, W=1.4, top=2.35, face='brick', para='bars'),
    ex('Sacca San Biagio footbridge', (-1930.5, -875.1, -1916.0, -869.4, 1.9, 13.1), kind='girder', S=11.4, W=2.5, top=2.75, face='istria', para='bars'),
    ex('Ponte del Monastero', (-1947.7, -821.0, -1951.0, -839.0, 3.1, 15.9), kind='girder', S=13.0, W=2.6, top=2.75, face='istria', para='bars'),
    ex('Ponte del Prestin', (-673.9, 94.5, -666.2, 76.5, 5.5, 11.4), kind='arch', S=6.1, W=2.6, H=2.4, face='brick', para='bars'),
    ex('Ponte dei Pignoli', (-116.0, 217.8, -127.0, 225.0, 2.4, 10.6), kind='arch', S=8.2, a=5.6, b=5.6, W=3.0, H=2.4, face='brick', para='bars'),
    dict(name='Ponte dei Tre Ponti (pier)', x=P[0], y=P[1], rot=-6.5, card=dict(kind='pier', a=2.25, b=2.25, W=4.6, top=TOP, face='brick')),
    ex('Ponte dei Tre Ponti (north)', (P[0] + .1, P[1] + 2.2, -1492.6, 361.0, 0, 10.9), kind='arch', S=10.2, a=5.45, W=3.6, H=3.15, zs=.4, top=TOP, face='brick', para='scroll', posts='stone', high='a'),
    ex('Ponte dei Tre Ponti (south)', (P[0], P[1] - 2.2, -1493.9, 329.4, 0, 7.1), kind='arch', S=6.6, a=3.55, W=3.6, H=3.05, zs=.4, top=TOP, face='brick', para='scroll', posts='stone', high='a'),
    dict(name='Ponte dei Tre Ponti (west)', x=P[0] - 2.2, y=P[1] + .3, rot=171.8, card=dict(kind='stair', a=0.0, b=13.2, W=3.6, top=TOP, face='brick', para='scroll', posts='stone', high='a')),
]
# lines that stand for nothing real, looked at one by one
GONE = {1: 'a gangway of three metres on the open shore, not a bridge', 446: 'a landing stage, not a bridge', 447: 'a landing stage, not a bridge', 874: 'a road bridge on the sea wall: the game has open sea there'}
NOWALL = ('Ponte Chiodo', 'Ponte del Diavolo')          # the bridges without a parapet
