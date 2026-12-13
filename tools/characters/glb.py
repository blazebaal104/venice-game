import json,struct,numpy as np
CT={5120:np.int8,5121:np.uint8,5122:np.int16,5123:np.uint16,5125:np.uint32,5126:np.float32}
NC={'SCALAR':1,'VEC2':2,'VEC3':3,'VEC4':4,'MAT4':16}
class GLB:
    def __init__(s,path):
        b=open(path,'rb').read(); L=struct.unpack('<I',b[12:16])[0]
        s.j=json.loads(b[20:20+L]); o=20+L; BL=struct.unpack('<I',b[o:o+4])[0]; s.bin=b[o+8:o+8+BL]
    def view(s,i):
        bv=s.j['bufferViews'][i]; o=bv.get('byteOffset',0); return s.bin[o:o+bv['byteLength']]
    def acc(s,i):
        a=s.j['accessors'][i]; bv=s.j['bufferViews'][a['bufferView']]; n=NC[a['type']]; dt=CT[a['componentType']]
        o=bv.get('byteOffset',0)+a.get('byteOffset',0); st=bv.get('byteStride',0); isz=np.dtype(dt).itemsize*n
        if st and st!=isz:
            raw=np.frombuffer(s.bin,np.uint8,count=st*(a['count']-1)+isz,offset=o)
            arr=np.lib.stride_tricks.as_strided(raw,(a['count'],isz),(st,1)).copy().view(dt).reshape(a['count'],n)
        else: arr=np.frombuffer(s.bin,dt,count=a['count']*n,offset=o).reshape(a['count'],n).copy()
        if a.get('normalized'):
            arr=arr.astype(np.float32)/np.iinfo(dt).max
        return arr
    def image(s,i):
        im=s.j['images'][i]; return s.view(im['bufferView']), im.get('mimeType')
