"""Prints the self-test's photos of the water (scia-*) into the job log, small JPEGs in base64, so a session that can
read the logs (not the artifacts) can look at them: @@FILE name / @@L chunk / @@END (tools/blender/boats/dump_b64.py's
format)."""
import base64, io, os, sys
from PIL import Image
d = sys.argv[1]
for n in sorted(os.listdir(d)):
    if not n.endswith('.png') or not (n.startswith(('scia-', 'menu', 'personaggio', 'pilota', 'ora-')) or n in ('canal-grande.png', 'realistic.png')): continue
    im = Image.open(os.path.join(d, n)).convert('RGB')
    b = io.BytesIO(); im.save(b, 'JPEG', quality=84)
    s = base64.b64encode(b.getvalue()).decode(); name = n[:-4] + '.jpg'
    print('@@FILE', name, len(s))
    for i in range(0, len(s), 8000): print('@@L', s[i:i + 8000])
    print('@@END', name)
