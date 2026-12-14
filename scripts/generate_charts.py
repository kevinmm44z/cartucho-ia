from __future__ import annotations

import shutil
import struct
import subprocess
import tempfile
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "assets"
ASSETS.mkdir(parents=True, exist_ok=True)

BG = "#0D1117"
PANEL = "#161B22"
BORDER = "#30363D"
TEXT = "#F0F6FC"
MUTED = "#8B949E"
CYAN = "#00E5FF"
GREEN = "#00E676"
CORAL = "#FF5252"
AMBER = "#FFD740"
GRID = "#21262D"


def svg_head(width: int, height: int) -> str:
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}">
<rect width="100%" height="100%" fill="{BG}"/>
<defs>
  <filter id="shadow" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="5" stdDeviation="8" flood-color="#000" flood-opacity="0.38"/></filter>
  <marker id="arr" markerWidth="10" markerHeight="10" refX="8" refY="3" orient="auto" markerUnits="strokeWidth"><path d="M0,0 L0,6 L9,3 z" fill="#00E5FF"/></marker>
</defs>
'''


def text(x: float, y: float, value: str, size: int = 20, fill: str = TEXT, weight: str = "normal", anchor: str = "start") -> str:
    safe = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return f'<text x="{x}" y="{y}" fill="{fill}" font-family="DejaVu Sans,Arial,sans-serif" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}">{safe}</text>'


def rect(x: float, y: float, w: float, h: float, rx: float = 14, fill: str = PANEL, stroke: str = BORDER, sw: float = 2) -> str:
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}" filter="url(#shadow)"/>'


def arrow(x1: float, y1: float, x2: float, y2: float, color: str = CYAN) -> str:
    return f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{color}" stroke-width="4" marker-end="url(#arr)"/>'


def set_png_dpi(path: Path, dpi: int = 300) -> None:
    raw = path.read_bytes()
    sig = raw[:8]
    pos = 8
    ppm = round(dpi / 0.0254)
    chunk_data = struct.pack(">II", ppm, ppm) + b"\x01"
    chunk = b"pHYs" + chunk_data
    chunk_crc = struct.pack(">I", zlib.crc32(chunk) & 0xffffffff)
    out = bytearray(sig)
    while pos < len(raw):
        length = struct.unpack(">I", raw[pos:pos+4])[0]
        kind = raw[pos+4:pos+8]
        end = pos + 12 + length
        if kind == b"IHDR":
            out += raw[pos:end]
            out += struct.pack(">I", 9) + chunk + chunk_crc
        else:
            out += raw[pos:end]
        pos = end
    path.write_bytes(bytes(out))


def convert_svg(svg: str, output: Path) -> None:
    with tempfile.NamedTemporaryFile(suffix=".svg", delete=False) as f:
        f.write(svg.encode("utf-8")); temp=Path(f.name)
    sips = shutil.which("sips")
    if sips:
        r = subprocess.run([sips, "-s", "format", "png", str(temp), "--out", str(output)], stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        if r.returncode == 0:
            temp.unlink(missing_ok=True); set_png_dpi(output); return
    ffmpeg = shutil.which("ffmpeg")
    if ffmpeg:
        r = subprocess.run([ffmpeg, "-y", "-i", str(temp), str(output)], stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        if r.returncode == 0:
            temp.unlink(missing_ok=True); set_png_dpi(output); return
    raise RuntimeError("No PNG converter available (sips or ffmpeg required)")


def hero() -> str:
    w,h=1400,420
    s=svg_head(w,h)
    for x in range(0,w,70): s += f'<line x1="{x}" y1="0" x2="{x}" y2="{h}" stroke="{GRID}" stroke-width="1" opacity="0.35"/>'
    for y in range(0,h,70): s += f'<line x1="0" y1="{y}" x2="{w}" y2="{y}" stroke="{GRID}" stroke-width="1" opacity="0.35"/>'
    s += text(700,105,"CARTUCHO-ENGRAM (TF-Engram)",58,CYAN,"bold","middle")
    s += text(700,155,"Memoria Estática en SSD / Flash para LLMs sin Entrenamiento",25,TEXT,"normal","middle")
    s += text(700,190,"0 Tokens Extra · PC Modesta · Android Offline",21,MUTED,"normal","middle")
    cards=[(100,"-64.4% Perplejidad","97.686 - 34.808 PPL",GREEN),(480,"77.91 MiB RAM","104.41 MiB en SSD",CYAN),(860,"0 Tokens Extra","Inyección Residual Directa",AMBER)]
    for x,title,sub,col in cards:
        s += rect(x,248,340,118,18,PANEL,BORDER)
        s += text(x+170,300,title,27,col,"bold","middle")
        s += text(x+170,338,sub,19,TEXT,"normal","middle")
    return s+'</svg>'


def architecture() -> str:
    w,h=1400,650
    s=svg_head(w,h)
    s += text(700,48,"TF-ENGRAM — Offline Compiler + Online Residual Engine",34,TEXT,"bold","middle")
    s += rect(55,82,1290,230,18,PANEL,BORDER)
    s += text(85,118,"OFFLINE · PC / CLI",19,CYAN,"bold")
    offline=[("Documentos",".pdf · .md · .txt"),("Doble Pasada","H_ctx - H_base"),("Filtro Sorpresa","Cross-Entropy"),("Cartucho","SQLite + float16")]
    xs=[90,380,690,1000]
    for i,(title,sub) in enumerate(offline):
        s += rect(xs[i],145,250,112,14,"#161B22",CYAN if i in (0,3) else BORDER)
        s += text(xs[i]+125,190,title,20,TEXT,"bold","middle")
        s += text(xs[i]+125,224,sub,17,MUTED,"normal","middle")
        if i<3: s += arrow(xs[i]+250,201,xs[i+1]-10,201,CYAN)
    s += rect(55,344,1290,238,18,PANEL,BORDER)
    s += text(85,380,"ONLINE · PC / FUTURE ANDROID",19,GREEN,"bold")
    online=[("Input Tokens",""),("Embed Pre-Hook",""),("Early-Exit L-r","Top-4 · r=6"),("Prefetch SSD","LRU RAM"),("Capa Final L","g_t residual"),("Respuesta","0 tokens extra")]
    xs=[75,285,495,705,915,1125]
    for i,(title,sub) in enumerate(online):
        wb=155
        s += rect(xs[i],420,wb,112,14,"#161B22",GREEN if i in (0,5) else BORDER)
        s += text(xs[i]+wb/2,468,title,16,TEXT,"bold","middle")
        if sub: s += text(xs[i]+wb/2,500,sub,14,MUTED,"normal","middle")
        if i<5: s += arrow(xs[i]+wb,476,xs[i+1]-10,476,CYAN)
    s += text(700,626,"h'_t = h_t + g_t · m_t ·  no model weight training",18,MUTED,"normal","middle")
    return s+'</svg>'


def ppl() -> str:
    w,h=1100,550
    s=svg_head(w,h)
    s += text(550,48,"Perplejidad sobre el manual técnico no visto",30,TEXT,"bold","middle")
    left,bottom,right,top=95,460,1040,90
    def yscale(v): return bottom-(v/110)*(bottom-top)
    for v in range(0,111,20):
        y=yscale(v); s += f'<line x1="{left}" y1="{y}" x2="{right}" y2="{y}" stroke="{GRID}" stroke-width="1"/>'
        s += text(left-12,y+5,str(v),15,MUTED,"normal","end")
    yb=yscale(97.686)
    s += f'<line x1="{left}" y1="{yb}" x2="{right}" y2="{yb}" stroke="{CORAL}" stroke-width="3" stroke-dasharray="10 8"/>'
    s += text(right,yb-12,"Modelo Base Qwen2.5-0.5B 97.686 PPL",17,CORAL,"bold","end")
    vals=[(.25,65.695),(0.50,47.043),(0.75,38.331),(1.00,34.808)]
    pts=[]
    for i,(a,v) in enumerate(vals):
        x=left+i*(right-left)/(len(vals)-1); y=yscale(v); pts.append((x,y))
        s += f'<circle cx="{x}" cy="{y}" r="10" fill="{CYAN}" stroke="{TEXT}" stroke-width="3"/>'
        s += text(x,y-20,f"{v:.3f}",18,CYAN,"bold","middle")
        s += text(x,bottom+32,f"α={a:.2f}",16,MUTED,"normal","middle")
    s += f'<polyline points="{" ".join(f"{x},{y}" for x,y in pts)}" fill="none" stroke="{GREEN}" stroke-width="5"/>'
    s += rect(710,95,300,82,14,PANEL,GREEN)
    s += text(860,125,"-64.4% Perplejidad",24,GREEN,"bold","middle")
    s += text(860,155,"0 tokens extra",16,TEXT,"normal","middle")
    s += text(550,520,"Residual injection strength alpha",17,MUTED,"normal","middle")
    s += text(25,275,"PPL",18,MUTED,"bold","middle")
    return s+'</svg>'


def gating_ram() -> str:
    w,h=1300,520
    s=svg_head(w,h)
    s += text(650,42,"Gating Safety & SSD-RAM Decoupling",30,TEXT,"bold","middle")
    s += rect(40,75,610,390,18,PANEL,BORDER)
    s += rect(650,75,610,390,18,PANEL,BORDER)
    s += text(345,112,"Residual Gate Validation",21,TEXT,"bold","middle")
    labels=["Hechos en SSD","Preguntas Normales","Colisión Forzada"]
    sim=[.9999,0,.4634]; gate=[.8580,0,.0384]
    base_y=390
    for i,label in enumerate(labels):
        x=125+i*175
        s += f'<rect x="{x}" y="{base_y-gate[i]*260}" width="38" height="{gate[i]*260}" rx="6" fill="{CYAN}"/>'
        s += f'<rect x="{x+46}" y="{base_y-sim[i]*260}" width="38" height="{sim[i]*260}" rx="6" fill="{GREEN}"/>'
        s += text(x+42,base_y+28,label,14,MUTED,"normal","middle")
        s += text(x+19,base_y-gate[i]*260-8,f"{gate[i]:.4f}",14,CYAN,"bold","middle")
        s += text(x+65,base_y-sim[i]*260-8,f"{sim[i]:.4f}",14,GREEN,"bold","middle")
    s += rect(95,436,16,16,2,GREEN,GREEN)
    s += text(117,450,"sim",15,TEXT,"normal")
    s += rect(190,436,16,16,2,CYAN,CYAN)
    s += text(212,450,"g_t",15,TEXT,"normal")
    s += text(955,112,"SSD vs. Process RAM",21,TEXT,"bold","middle")
    rows=[("SSD Cartucho",104.41,CORAL),("Base RAM",211.61,AMBER),("Sync SSD RAM",164.83,CYAN),("Early-Exit RAM",77.91,GREEN)]
    maxv=220; y0=165
    for i,(label,v,col) in enumerate(rows):
        y=y0+i*67
        s += text(680,y+24,label,15,TEXT,"normal")
        s += rect(835,y,330,34,8,"#0D1117",BORDER)
        bw=330*v/maxv
        s += f'<rect x="835" y="{y}" width="{bw}" height="34" rx="8" fill="{col}"/>'
        s += text(1170,y+24,f"{v:.2f} MiB",15,col,"bold","end")
    s += rect(830,438,390,50,12,PANEL,GREEN)
    s += text(1025,470,"51.67% Cache Hit Rate",20,GREEN,"bold","middle")
    return s+'</svg>'


def main():
    outputs={"hero_banner.png":hero(),"architecture_flow.png":architecture(),"benchmark_ppl.png":ppl(),"benchmark_gating_and_ram.png":gating_ram()}
    for name,svg in outputs.items():
        convert_svg(svg,ASSETS/name)
        print(f"generated {ASSETS/name} ({(ASSETS/name).stat().st_size} bytes)")


if __name__=="__main__":
    main()
