"""Print the photos and game meshes of OUTDIR into the job log as base64 (the session that runs the workflow can read
logs but not artifacts). Lines: @@FILE name / @@L chunk / @@END"""
import base64, os, sys
d = sys.argv[1]
for n in sorted(os.listdir(d)):
    if not (n.endswith('.jpg') or n.endswith('.mesh')): continue
    b = base64.b64encode(open(os.path.join(d, n), 'rb').read()).decode()
    print('@@FILE', n, len(b))
    for i in range(0, len(b), 8000): print('@@L', b[i:i + 8000])
    print('@@END', n)
