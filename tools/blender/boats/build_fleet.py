"""(fleet-blender branch) review renders of the catalogue's boat models: runs render_catalog.py. Round 1"""
import os, sys
HERE = os.path.dirname(os.path.abspath(__file__))
sys.argv = [sys.argv[0], '--', sys.argv[-1]]
exec(open(os.path.join(HERE, 'render_catalog.py')).read())
