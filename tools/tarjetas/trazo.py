"""Trazo de las tarjetas a partir de las pasadas 3D: contorno plano (vitral, mosaico) y grabado a línea (cuero)."""
import numpy as np,sys
from PIL import Image,ImageFilter
from multiprocessing import Pool
def L(n): return np.asarray(Image.open('p/'+n+'.png').convert('RGBA')).astype(np.float32)/255
def grad(a,k=1):
    e=np.zeros(a.shape[:2],np.float32)
    for dy,dx in ((0,k),(k,0)):
        d=np.abs(np.roll(a,(dy,dx),(0,1))-a); d=d if d.ndim==2 else d.max(2); e=np.maximum(e,np.maximum(d,np.roll(d,(-dy,-dx),(0,1))))
    return e
def blur(a,r): return np.asarray(Image.fromarray((np.clip(a,0,1)*255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(r))).astype(np.float32)/255
def dil(a,r): return np.asarray(Image.fromarray((a*255).astype(np.uint8)).filter(ImageFilter.MaxFilter(r))).astype(np.float32)/255
def one(k):
    st=k.split('_')[0]; c,n,d,i=(L(k+'_'+x) for x in ('color','normal','depth','id')); a=c[...,3]
    sil=(grad((a>.5).astype(np.float32))>.5).astype(np.float32); idc=np.where(i[...,3:]>.5,i[...,:3],0); ide=(grad(idc)>.06).astype(np.float32); dep=(grad(np.where(a>.5,d[...,0],0))>.012).astype(np.float32); nor=(grad(np.where(a[...,None]>.5,n[...,:3],0))>.42).astype(np.float32)
    H,W=a.shape; Y,X=np.mgrid[0:H,0:W].astype(np.float32)
    if st in('vitral','mosaico'):
        big,small=(9,3 if k.endswith('ship') else 5) if st=='vitral' else (7,3); ink=np.maximum(dil(sil,big),dil(np.maximum(ide,np.maximum(dep,nor*.9)),small)); ink=blur(ink,.9); col=np.array([22,16,30] if st=='vitral' else [58,28,20],np.float32)/255
        A=np.maximum(a,ink); rgb=np.where(a[...,None]>0,c[...,:3],col)
        if st=='mosaico':
            rng=np.random.default_rng(3); g=blur(rng.random((H,W)).astype(np.float32),2.2); g=(g-g.mean())/g.std(); rgb=rgb*(1+.045*g[...,None])
        rgb=rgb*(1-ink[...,None])+col*ink[...,None]; o=np.dstack([rgb,A])
    elif st=='cuero':
        l=(c[...,:3]@np.array([.3,.59,.11],np.float32)); l=blur(l,1.2); nz=n[...,:3]*2-1; w=blur(np.random.default_rng(5).random((H//8+1,W//8+1)).astype(np.float32),1.5); w=np.asarray(Image.fromarray(w).resize((W,H),3)); w=(w-w.mean())/w.std()
        def lines(th,per,bend,dark,lo,hi):
            ph=(X*np.sin(th)+Y*np.cos(th))/per+bend*nz[...,0]*np.sin(th+.6)+bend*nz[...,1]*.9+w*.06; tri=np.abs((ph%1)*2-1); cov=np.clip((hi-dark)/(hi-lo),0,.94); return np.clip((cov-tri)*per/2.2+.5,0,1)*(cov>.03)
        ink=np.maximum(lines(.62,10,1.5,l,.05,.80),lines(-.75,10,1.2,l,-.05,.40)); ink=np.maximum(ink,(l<.09)*1.0)*(a>.5)
        e=blur(np.maximum(dil(sil,5),dil(np.maximum(ide,np.maximum(dep,nor)),3)),.8); ink=np.maximum(ink,e); fill=(a*.62)
        paper=np.array([250,238,208],np.float32)/255; inkc=np.array([62,34,16],np.float32)/255; A=np.maximum(fill,ink); rgb=paper*(1-ink[...,None])+inkc*ink[...,None]; o=np.dstack([rgb,A])
    else: o=c
    Image.fromarray((np.clip(o,0,1)*255).astype(np.uint8)).save('p/'+k+'_out.png')
if __name__=='__main__':
    with Pool(4) as p: p.map(one,sys.argv[1:])
