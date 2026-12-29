"""Sintetiza los efectos de sonido originales. Uso: python gensounds.py carpeta_salida"""
import sys, wave, numpy as np
R = 22050; rng = np.random.default_rng(4)
def tone(f, d, dec=6, h=(1, .4, .15)): t = np.arange(int(R*d))/R; return sum(a*np.sin(2*np.pi*f*(i+1)*t) for i, a in enumerate(h))*np.exp(-dec*t)*np.minimum(1, t*200)
def mix(parts, d):
    o = np.zeros(int(R*d))
    for at, s in parts: i = int(at*R); s = s[:len(o)-i]; o[i:i+len(s)] += s
    return o
S = {
 'turn': mix([(0, tone(523, .25, 8)), (.12, tone(784, .4, 6))], .55),
 'win': mix([(i*.14, tone(f, .7, 4)) for i, f in enumerate((392, 494, 587, 784))]+[(.6, tone(988, 1, 3)), (.6, tone(587, 1, 3))], 1.7),
}
for n, s in S.items():
    s = s/np.abs(s).max()*.85
    with wave.open(f'{sys.argv[1]}/{n}.wav', 'wb') as w: w.setnchannels(1); w.setsampwidth(2); w.setframerate(R); w.writeframes((s*32767).astype('<i2').tobytes())
