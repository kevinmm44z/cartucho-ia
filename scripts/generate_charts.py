from pathlib import Path
import shutil, struct, subprocess, tempfile, zlib

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "assets"
ASSETS.mkdir(parents=True, exist_ok=True)

BG="#0B1220"; PANEL="#111827"; PANEL2="#172033"; BORDER="#2D3A55"
TEXT="#F8FAFC"; MUTED="#AAB6CC"; CYAN="#38BDF8"; GREEN="#34D399"
CORAL="#FB7185"; AMBER="#FBBF24"; BLUE="#60A5FA"


def svg_root(w,h):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}"><rect width="100%" height="100%" fill="{BG}"/><defs><marker id="arrow" markerWidth="10" markerHeight="10" refX="9" refY="5" orient="auto"><path d="M0,0 L10,5 L0,10 z" fill="{CYAN}"/></marker></defs>'

def tx(x,y,s,size=20,color=TEXT,weight="normal",anchor="start"):
    s=s.replace('&','&amp;').replace('<','&lt;').replace('>','&gt;')
    return f'<text x="{x}" y="{y}" fill="{color}" font-family="Arial,DejaVu Sans,sans-serif" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}">{s}</text>'

def box(x,y,w,h,title,subtitle="",accent=CYAN):
    out=f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="16" fill="{PANEL}" stroke="{BORDER}" stroke-width="2"/><rect x="{x}" y="{y}" width="9" height="{h}" rx="4" fill="{accent}"/>'
    out+=tx(x+24,y+38,title,21,TEXT,"bold")
    if subtitle: out+=tx(x+24,y+70,subtitle,16,MUTED)
    return out

def arrow(x1,y1,x2,y2,color=CYAN):
    return f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{color}" stroke-width="4" marker-end="url(#arrow)"/>'

def finish(svg,out):
    svg+='</svg>'
    import tempfile
    with tempfile.NamedTemporaryFile(suffix='.svg',delete=False) as f:
        f.write(svg.encode()); temp=Path(f.name)
    sips=shutil.which('sips')
    if sips:
        r=subprocess.run([sips,'-s','format','png',str(temp),'--out',str(out)],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        if r.returncode==0:
            temp.unlink(missing_ok=True)
            set_dpi(out)
            return
    raise RuntimeError('No sips converter available')

def set_dpi(path,dpi=300):
    raw=path.read_bytes(); pos=8; out=bytearray(raw[:8]); ppm=round(dpi/0.0254)
    chunk=b'pHYs'+struct.pack('>IIBB?',ppm,ppm,1,0,False)
    # Replaced below by a straightforward pHYs chunk without unit mismatch.
    chunk=b'pHYs'+struct.pack('>IIB',ppm,ppm,1)
    chunk+=struct.pack('>I',zlib.crc32(chunk)&0xffffffff)
    while pos<len(raw):
        n=struct.unpack('>I',raw[pos:pos+4])[0]; typ=raw[pos+4:pos+8]; end=pos+n+12
        if typ==b'IHDR': out+=raw[pos:end]; out+=struct.pack('>I',9)+chunk
        else: out+=raw[pos:end]
        pos=end
    path.write_bytes(bytes(out))


def hero():
    w,h=1400,420; s=svg_root(w,h)
    s+=tx(700,82,'CARTUCHO-ENGRAM (TF-ENGRAM)',52,CYAN,'bold','middle')
    s+=tx(700,128,'Memoria especializada fuera del modelo',27,TEXT,'bold','middle')
    s+=tx(700,164,'Documentos reales · SSD / Flash · cero pesos entrenados · cero tokens extra',20,MUTED,'normal','middle')
    cards=[(90,'-64.4%','Perplejidad','97.686 → 34.808',GREEN),(530,'77.91 MiB','RAM Early-Exit','104.41 MiB en disco',CYAN),(970,'0','tokens extra','Inyección residual directa',AMBER)]
    for x,big,label,small,color in cards:
        s+=f'<rect x="{x}" y="224" width="340" height="132" rx="18" fill="{PANEL}" stroke="{BORDER}" stroke-width="2"/><rect x="{x}" y="224" width="340" height="7" rx="3" fill="{color}"/>'
        s+=tx(x+170,276,big,34,color,'bold','middle'); s+=tx(x+170,310,label,20,TEXT,'bold','middle'); s+=tx(x+170,341,small,15,MUTED,'normal','middle')
    return s


def architecture():
    w,h=1400,650; s=svg_root(w,h)
    s+=tx(700,52,'Cómo entra el conocimiento y cómo se usa después',34,TEXT,'bold','middle')
    s+=tx(700,82,'Dos fases separadas: compilación fuera de la IA y recuperación durante la respuesta',17,MUTED,'normal','middle')
    s+=box(65,130,1270,205,'FASE 1 · COMPILADOR FUENTE / OFFLINE','La memoria se prepara una sola vez antes de usar el modelo.',CYAN)
    offline=[('1','Documento real','.pdf · .md · .txt'),('2','Dos pasadas','primera copia + segunda copia'),('3','Diferencia residual','H_ctx − H_base'),('4','Cartucho .engram','SQLite + float16 raw')]
    xs=[95,385,675,965]
    for i,(n,title,sub) in enumerate(offline):
        s+=f'<circle cx="{xs[i]+115}" cy="190" r="25" fill="{CYAN if i<3 else GREEN}"/><text x="{xs[i]+115}" y="198" fill="{BG}" font-size="19" font-family="Arial" font-weight="bold" text-anchor="middle">{n}</text>'
        s+=tx(xs[i]+115,232,title,19,TEXT,'bold','middle'); s+=tx(xs[i]+115,260,sub,14,MUTED,'normal','middle')
        if i<3: s+=arrow(xs[i]+210,190,xs[i+1]-25,190,CYAN)
    s+=box(65,360,1270,230,'FASE 2 · MOTOR DE INFERENCIA / ONLINE','El modelo conserva todos sus pesos originales.',GREEN)
    online=[('Texto de entrada',''),('Embed Pre-Hook','IDs rastreados'),('Capa intermedia','Early-Exit Top-4'),('Prefetch','SSD → caché LRU'),('Capa final','g_t valida y escala'),('Respuesta','0 tokens extra')]
    xs=[75,280,485,690,895,1100]
    for i,(title,sub) in enumerate(online):
        s+=f'<rect x="{xs[i]}" y="425" width="220" height="110" rx="14" fill="{PANEL2}" stroke="{BORDER}" stroke-width="2"/>'
        s+=tx(xs[i]+110,469,title,17,TEXT,'bold','middle')
        if sub:s+=tx(xs[i]+110,500,sub,14,MUTED,'normal','middle')
        if i<5:s+=arrow(xs[i]+220,480,xs[i+1]-8,480,CYAN)
    s+=tx(700,630,'h_ t  →  h\'_t = h_t + g_t · m_t',22,CYAN,'bold','middle')
    return s


def ppl():
    w,h=1100,550; s=svg_root(w,h)
    s+=tx(550,48,'Perplejidad en el manual técnico no visto',30,TEXT,'bold','middle')
    left,bottom,right,top=100,450,1035,90
    def y(v): return bottom-(v/110)*(bottom-top)
    for v in range(0,111,20):
        yy=y(v); s+=f'<line x1="{left}" y1="{yy}" x2="{right}" y2="{yy}" stroke="{BORDER}" stroke-width="1"/>'; s+=tx(left-18,yy+5,str(v),14,MUTED,'normal','end')
    ybase=y(97.686)
    s+=f'<line x1="{left}" y1="{ybase}" x2="{right}" y2="{ybase}" stroke="{CORAL}" stroke-width="3" stroke-dasharray="12 9"/>'
    s+=tx(right,ybase-12,'Modelo base 97.686 PPL',16,CORAL,'bold','end')
    vals=[(.25,65.695),(.50,47.043),(.75,38.331),(1.0,34.808)]
    pts=[]
    for i,(a,v) in enumerate(vals):
        xx=left+i*(right-left)/3; yy=y(v); pts.append((xx,yy))
        s+=f'<circle cx="{xx}" cy="{yy}" r="11" fill="{GREEN}" stroke="{TEXT}" stroke-width="3"/>'
        s+=tx(xx,yy-20,f'{v:.3f}',18,GREEN,'bold','middle'); s+=tx(xx,bottom+32,f'alpha = {a:.2f}',14,MUTED,'normal','middle')
    s+=f'<polyline points="{" ".join(f"{x},{yy}" for x,yy in pts)}" fill="none" stroke="{CYAN}" stroke-width="5"/>'
    s+=f'<rect x="720" y="88" width="300" height="82" rx="14" fill="{PANEL2}" stroke="{GREEN}" stroke-width="2"/>'
    s+=tx(870,125,'-64.4% PPL',26,GREEN,'bold','middle'); s+=tx(870,154,'sin agregar contexto',14,TEXT,'normal','middle')
    s+=tx(550,520,'Factor alpha aplicado a m_t',16,MUTED,'normal','middle')
    return s


def gate_ram():
    w,h=1300,520; s=svg_root(w,h)
    s+=tx(650,42,'Qué recuerda, qué bloquea y cuánta RAM usa',30,TEXT,'bold','middle')
    s+=f'<rect x="45" y="76" width="610" height="390" rx="18" fill="{PANEL}" stroke="{BORDER}" stroke-width="2"/>'
    s+=f'<rect x="645" y="76" width="610" height="390" rx="18" fill="{PANEL}" stroke="{BORDER}" stroke-width="2"/>'
    s+=tx(350,112,'Seguridad de la compuerta',21,TEXT,'bold','middle')
    labels=['Hechos en SSD','Preguntas normales','Colisión forzada']; sims=[.9999,0,.4634]; gates=[.8580,0,.0384]
    base=390
    for i,label in enumerate(labels):
        x=125+i*175
        s+=f'<rect x="{x}" y="{base-gates[i]*260}" width="38" height="{gates[i]*260}" rx="6" fill="{CYAN}"/>'
        s+=f'<rect x="{x+48}" y="{base-sims[i]*260}" width="38" height="{sims[i]*260}" rx="6" fill="{GREEN}"/>'
        s+=tx(x+43,base+28,label,13,MUTED,'normal','middle')
        s+=tx(x+19,base-gates[i]*260-9,f'{gates[i]:.4f}',13,CYAN,'bold','middle')
        s+=tx(x+67,base-sims[i]*260-9,f'{sims[i]:.4f}',13,GREEN,'bold','middle')
    s+=f'<rect x="95" y="435" width="16" height="16" rx="3" fill="{GREEN}"/>'; s+=tx(120,449,'similitud',14,TEXT)
    s+=f'<rect x="220" y="435" width="16" height="16" rx="3" fill="{CYAN}"/>'; s+=tx(245,449,'g_t',14,TEXT)
    s+=tx(950,112,'Cartucho en disco vs. RAM',21,TEXT,'bold','middle')
    rows=[('Cartucho SSD',104.41,CORAL),('Modelo base RAM',211.61,AMBER),('Síncrono RAM',164.83,CYAN),('Early-Exit RAM',77.91,GREEN)]
    for i,(label,v,color) in enumerate(rows):
        y=165+i*67
        s+=tx(680,y+24,label,15,TEXT,'normal')
        s+=f'<rect x="830" y="{y}" width="330" height="34" rx="8" fill="{PANEL2}" stroke="{BORDER}" stroke-width="1"/>'
        s+=f'<rect x="830" y="{y}" width="{330*v/220}" height="34" rx="8" fill="{color}"/>'
        s+=tx(1180,y+24,f'{v:.2f} MiB',15,color,'bold','end')
    s+=f'<rect x="830" y="438" width="390" height="50" rx="12" fill="{PANEL2}" stroke="{GREEN}" stroke-width="2"/>'
    s+=tx(1025,470,'51.67% Cache Hit Rate',20,GREEN,'bold','middle')
    return s


def main():
    outputs={'hero_banner.png':hero,'architecture_flow.png':architecture,'benchmark_ppl.png':ppl,'benchmark_gating_and_ram.png':gate_ram}
    for name,fn in outputs.items():
        svg=svg_root(1400,420) if False else fn()
        out=ASSETS/name
        finish(svg,out)
        print(name,out.stat().st_size)

if __name__=='__main__': main()
