"""(fleet-blender branch) review renders. mode.txt: 'ob' = the outboard (build_fleet_real.py, outboard views only),
'cat' = the catalogue's boat models (render_catalog.py). Round 6"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
OUTDIR = sys.argv[-1]
MODE = open(os.path.join(HERE, 'mode.txt')).read().split()
if 'ob' in MODE:
    os.environ['FLEET_VIEWS'] = 'ob'
    sys.argv = [sys.argv[0], '--', OUTDIR]
    exec(open(os.path.join(HERE, 'build_fleet_real.py')).read())
if 'cat' in MODE:
    sys.argv = [sys.argv[0], '--', OUTDIR]
    exec(open(os.path.join(HERE, 'render_catalog.py')).read())
