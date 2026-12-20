# Barche acquistabili (modelli Blender)

Ogni barca ha il suo script, modellato da zero con un metodo suo (nessuna geometria in comune).
`studio.py` fa solo scena, materiali, export e foto.

| # | Script | Barca | Metodo dello scafo |
|---|---|---|---|
| 1 | albatro28race.py | Albatro 28 Race (top di gamma) | guscio unico scafo+coperta, gradino, carena a V nera |
| 2 | keylargo27.py | Sessa Key Largo 27 | loft tra 4 linee (chiglia, spigolo, nocca, capodibanda) |
| 3 | shadow19.py | Ranieri Shadow 19 | tabella delle ordinate + Catmull-Rom |
| 4 | adriatic195.py | Adriatic 19.5 | loft longitudinale su 8 linee |
| 5 | asmarine580.py | AS Marine 580 | box modelling con bmesh (estrusione + V) |
| 6 | selemar570.py | Selemar 570 Open | patch di Coons |
| 7 | montauk170.py | Boston Whaler Montauk 170 | gabbia subdivision, carena a tre scafi |
| 8 | cofano520.py | Cofano Brube Spazio 520 | sezioni a superellisse |
| 9 | barchino.py | Barchino veneziano (fascia media) | pannelli rigati sviluppabili |
| 10 | topa.py | Topa | fasciame a corsi separati, specchio di poppa |
| 11 | topetta.py | Topetta (economica) | fasciame su spigolo, dritto di prua inclinato |

Nessuna ha il motore: il fuoribordo è un sistema a parte (da fare).

Build (serve il modulo `bpy`: `pip install bpy`):

    python3 <script>.py OUTDIR            # OUTDIR/<nome>.mesh, <nome>_glass.mesh e 4 foto
    python3 <script>.py OUTDIR --norender # solo le mesh

Formato mesh: zlib, big-endian, int numero vertici, poi pos3 nrm3 uv2 attr4 per vertice (attr = -1-lucido, r, g, b).
