"""Dados de cada mapa, dibujados de frente con relieve y material. Uso:
  python dados.py carpeta                                        todas las variantes, <material>_<cara>.png de 256x256
  python dados.py ../../app/src/main/assets/estilos/dados --app  las cinco que usa la app"""
import numpy as np, os, sys
from PIL import Image
N=512
Y,X=np.mgrid[0:N,0:N].astype(np.float32); X=(X+.5)/N*2-1; Y=(Y+.5)/N*2-1
PIPS={1:[4],2:[2,6],3:[2,4,6],4:[0,2,6,8],5:[0,2,4,6,8],6:[0,2,3,5,6,8]}
def smooth(a,b,x): t=np.clip((x-a)/(b-a),0,1); return t*t*(3-2*t)
def noise(sx,sy,seed,octs=4):
    r=np.random.default_rng(seed); o=np.zeros((N,N),np.float32); amp=1; tot=0
    for k in range(octs):
        w,h=max(2,int(sx*2**k)),max(2,int(sy*2**k)); im=Image.fromarray(r.random((h,w)).astype(np.float32)).resize((N,N),Image.BICUBIC); o+=amp*np.asarray(im); tot+=amp; amp*=.5
    return o/tot
def box(h,r): qx=np.abs(X)-h+r; qy=np.abs(Y)-h+r; return np.hypot(np.maximum(qx,0),np.maximum(qy,0))+np.minimum(np.maximum(qx,qy),0)-r
def col(h): return np.array([int(h[i:i+2],16) for i in (1,3,5)],np.float32)/255
def mix(a,b,t): t=np.asarray(t,np.float32); t=t[...,None] if t.ndim==2 else t; return a*(1-t)+b*t
def light(rgb,H,spec=.3,shin=30,amb=.55,metal=None):
    """Sombrea [rgb] con la altura [H]: luz desde arriba a la izquierda."""
    gy,gx=np.gradient(H,2/N); n=np.stack([-gx,-gy,np.ones_like(H)],-1); n/=np.linalg.norm(n,axis=-1,keepdims=True)
    L=np.array([-.45,-.62,.64]); L=L/np.linalg.norm(L); V=np.array([0,0,1.]); R=(L+V)/np.linalg.norm(L+V)
    d=np.clip(n@L,0,1)/L[2]; s=np.clip(n@R,0,1)**shin/(R[2]**shin)*.0+np.clip(n@R,0,1)**shin
    out=rgb*(amb+(1-amb)*d)[...,None]; c=np.ones(3) if metal is None else metal
    return out+(np.asarray(spec)[...,None] if np.ndim(spec) else spec)*s[...,None]*c
def pips(v,r,at=.46):
    d=np.full((N,N),9.,np.float32)
    for i in PIPS[v]: d=np.minimum(d,np.hypot(X-at*(i%3-1),Y-at*(i//3-1)))
    return d
def bevel(d,w,h): t=np.clip(-d/w,0,1); return h*np.sqrt(np.clip(1-(1-t)**2,0,1))
def out(rgb,d): 
    a=smooth(.006,-.006,d); im=np.dstack([np.clip(rgb,0,1),a]); return Image.fromarray((im*255+.5).astype(np.uint8),'RGBA').resize((256,256),Image.LANCZOS)
def dent(d,r,depth): return -depth*np.sqrt(np.clip(1-(d/r)**2,0,1))

def plastico(v):
    d=box(.96,.3); p=pips(v,.17); H=bevel(d,.3,.16)+dent(p,.18,.07)
    c=mix(np.broadcast_to(col('#f7f4ec'),(N,N,3)),col('#15171b'),smooth(.18,.165,p)); g=light(c,H,.33,45,.5)
    return out(g+.05*smooth(.2,-1,Y)[...,None]*(p>.19)[...,None],d)
def madera(v):
    d=box(.95,.22); p=pips(v,.16); g=noise(3,26,5,3); ring=.5+.5*np.sin((Y*7+X*.6+g*6)*3.2)
    c=mix(mix(np.broadcast_to(col('#e3b777'),(N,N,3)),col('#b97f43'),ring*.55),col('#8c5a2b'),smooth(.62,.8,noise(4,70,9,2))*.5)
    c=mix(c,col('#2c170a'),smooth(.18,.16,p)); H=bevel(d,.2,.12)+dent(p,.175,.055)+.004*g; return out(light(c,H,.14,18,.52),d)
def vidrio(v,a,b,pip,seed,frame):
    """Paños de vidrio unidos con plomo. El reparto de paños es igual en las seis caras para que solo cambien los puntos."""
    d=box(.96,.2); p=pips(v,.17); r=np.random.default_rng(seed); ang=np.arctan2(Y,X); rad=np.maximum(np.abs(X),np.abs(Y))
    # Centro liso y un marco de vidrios de colores: con cortes en el centro los puntos se leían peor.
    k=np.clip(((np.where(np.abs(X)>np.abs(Y),Y,X)+.76)/1.52*4).astype(int),0,3)+4*np.where(np.abs(X)>np.abs(Y),(X>0)*1,2+(Y>0)); s=np.where(np.abs(X)>np.abs(Y),Y,X)
    lead=np.abs(rad-.75); lead=np.where(rad>.75,np.minimum(lead,np.minimum(np.abs(s),np.minimum(np.abs(np.abs(s)-.38),np.abs(np.abs(X)-np.abs(Y))/1.414))),lead)
    zone=np.where(rad>.75,1+k,0); tone=r.random(24); tone[0]=.62
    n=noise(5,5,seed+1,4); glow=np.exp(-(X**2+Y**2)*1.05)
    c=mix(np.broadcast_to(col(a),(N,N,3)),col(b),np.clip(tone[zone]*.55+glow*.45+(n-.5)*.7,0,1)); F=np.stack([col(q) for q in frame])[(k*7+k//4)%len(frame)]*(.72+.5*tone[zone]+(n-.5)*.6)[...,None]; c=np.where((rad>.75)[...,None],F,c*(.78+.42*glow)[...,None])
    hal=np.exp(-np.clip(p-.17,0,9)*11)*.35; c=mix(c,col(pip),hal); c=mix(c,mix(np.broadcast_to(col(pip),(N,N,3)),np.ones(3),np.clip(1-p/.12,0,1)*.7),smooth(.18,.165,p))
    lead=np.where(p<.24,9,lead); L=np.maximum(np.maximum(smooth(.026,.014,lead),smooth(-.085,-.07,d)),smooth(.03,.018,np.abs(p-.195)))
    c=mix(c,col('#2a2d33'),L); H=.035*np.sqrt(L)+.012*n; return out(light(c,H,.28*L+.10,24,.72),d)
def piedra(v):
    """Hueso o piedra al modo romano: cada punto es un círculo tallado con un punto en el medio."""
    d=box(.95,.16)+(noise(9,9,3,3)-.5)*.045; p=pips(v,.17); n=noise(6,6,11,5); vein=np.abs(noise(3,5,21,4)-.5)
    c=mix(mix(np.broadcast_to(col('#efe3c8'),(N,N,3)),col('#cdb68c'),np.clip((n-.35)*1.5,0,1)),col('#a98c5e'),smooth(.03,.0,vein)*.45)
    g=np.maximum(smooth(.032,.016,np.abs(p-.165)),smooth(.088,.066,p)); c=mix(c,col('#6e1f14'),g*.96)
    c=mix(c,col('#8b6f45'),smooth(-.1,0,d)*.35); return out(light(c,bevel(d,.1,.07)-.035*g+.012*n,.06,12,.55),d)
def teselas(v):
    """Cara hecha con piedritas de mosaico."""
    d=box(.95,.12); p=pips(v,.17); m=11; r=np.random.default_rng(4); u=(X+.95)/1.9*m; w=(Y+.95)/1.9*m; i=np.clip(u.astype(int),0,m-1); j=np.clip(w.astype(int),0,m-1)
    e=np.minimum(np.minimum(u-i,1-(u-i)),np.minimum(w-j,1-(w-j))); t=r.random((m,m))[j,i]; edge=(i==0)|(j==0)|(i==m-1)|(j==m-1)
    c=mix(np.broadcast_to(col('#f3e9d2'),(N,N,3)),col('#d9c49a'),t); c=np.where(edge[...,None],mix(np.broadcast_to(col('#b5452b'),(N,N,3)),col('#7c2a1a'),t),c)
    gr=smooth(.1,.05,e); ring=smooth(.2,.188,p); c=mix(c,col('#8f7d5e'),gr*(1-ring)); c=mix(c,col('#14323a'),ring); H=.045*(1-gr)*(1-ring)+.04*np.sqrt(np.clip(1-(p/.19)**2,0,1))+.01*noise(20,20,8,2)
    return out(light(c,H+bevel(d,.05,.04),.16,20,.6),d)
def hueso(v):
    d=box(.95,.27)+(noise(6,6,31,3)-.5)*.03; p=pips(v,.17); n=noise(5,5,33,5); f=noise(40,5,35,3); cr=np.abs(noise(3,3,37,5)-.5)
    c=mix(np.broadcast_to(col('#f0dfb6'),(N,N,3)),col('#c99a56'),np.clip((n-.42)*1.6,0,1)*.75); c=mix(c,col('#8a5a28'),smooth(-.24,.02,d)*.75); c=mix(c,col('#7a5226'),smooth(.012,.0,cr)*.7*(p>.21)); c=c*(.94+.12*f)[...,None]
    c=mix(c,col('#7d4a1f'),np.exp(-np.clip(p-.16,0,9)*22)*.6); c=mix(c,col('#24120a'),smooth(.178,.158,p)); return out(light(c,bevel(d,.24,.12)+dent(p,.17,.05)+.008*n,.13,16,.55),d)
def cuero(v):
    d=box(.96,.2); p=pips(v,.17); r=np.random.default_rng(6); g=noise(46,46,41,2); n=noise(4,4,43,4)
    c=mix(np.broadcast_to(col('#8f5328'),(N,N,3)),col('#5b2f14'),np.clip(n*1.3-.2,0,1)); H=bevel(d,.14,.09)+.028*g
    q=d+.13; s=np.where(np.abs(X)>np.abs(Y),Y,X); st=(np.abs(q)<.02)&(np.abs(((s*8.5)%1)-.5)<.33)&(np.abs(s)<.74); c=mix(c,col('#f0dcb0'),st*.95); H=H-.02*smooth(.05,.02,np.abs(q))+.03*st
    R=smooth(.18,.17,p); dome=np.sqrt(np.clip(1-(p/.18)**2,0,1)); c=mix(c,np.array([.10,.05,.02]),np.exp(-np.clip(p-.17,0,9)*16)*.6); c=mix(c,col('#f0c566'),R); H=H*(1-R)+R*(.13+.13*dome)
    return out(light(c,H,.05+.75*R,22,.5),d)
def ebano(v,gold):
    d=box(.96,.2); p=pips(v,.17); g=noise(2,60,51,3); n=noise(3,20,53,3)
    c=mix(np.broadcast_to(col('#17100d'),(N,N,3)),col('#4a3023'),np.clip((g*.6+n*.4-.42)*2.6,0,1)); H=bevel(d,.14,.09)+.006*g
    fr=np.maximum(smooth(-.055,-.045,d),smooth(.014,.006,np.abs(d+.115))); G=mix(np.broadcast_to(col('#b67e2b'),(N,N,3)),col('#ffe7a4'),np.clip(.5-.42*(X+Y)*.8+.25*(n-.5),0,1)); c=mix(c,G,fr); H=H+.02*fr
    R=smooth(.182,.17,p); c=mix(c,G if gold else np.broadcast_to(col('#fbf3df'),(N,N,3)),R); 
    if not gold: c=mix(c,G,smooth(.016,.008,np.abs(p-.186))); H=H+.02*R*np.sqrt(np.clip(1-(p/.182)**2,0,1))
    else: H=H+.07*np.sqrt(np.clip(1-(p/.182)**2,0,1))
    return out(light(c,H,.22+.35*fr+(.35*R if gold else .05*R),26,.6),d)
ALL={'relieve_a':plastico,'relieve_b':madera,'vitral_a':lambda v:vidrio(v,'#0b1f6b','#3f7bea','#fff3c4',7,('#e2b23a','#2f9fb8','#c23b3b','#5b3a9e')),'vitral_b':lambda v:vidrio(v,'#a8641a','#ffd777','#3a0f3f',7,('#b8372f','#2c6fb0','#3c8a4c')),'mosaico_a':piedra,'mosaico_b':teselas,'cuero_a':hueso,'cuero_b':cuero,'ebano_a':lambda v:ebano(v,False),'ebano_b':lambda v:ebano(v,True)}
# Los que usa la app; los demás quedaron como variantes.
APP={'relieve':'relieve_a','vitral':'vitral_b','mosaico':'mosaico_a','cuero':'cuero_a','ebano':'ebano_a'}
if __name__=='__main__':
    os.makedirs(sys.argv[1],exist_ok=True)
    if '--app' in sys.argv: # una tira por mapa con las seis caras, de 1 a 6
        for k,m in APP.items():
            o=Image.new('RGBA',(256*6,256))
            for v in range(1,7): o.paste(ALL[m](v),((v-1)*256,0))
            o.save(f'{sys.argv[1]}/{k}.webp',quality=88,method=6)
    else:
        for k,f in ALL.items():
            for v in range(1,7): f(v).save(f'{sys.argv[1]}/{k}_{v}.png')
