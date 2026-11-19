"""One geometry -> Android adaptive-icon vectors (+ monochrome) and an SVG preview sheet."""
import sys, os
res, out = sys.argv[1], sys.argv[2]

# Car-front silhouette on the 108x108 adaptive canvas. Holes (windscreen, headlights, grille) are
# real cut-outs via evenOdd, so the same shape works as monochrome/themed and notification icon.
BODY = ("M30,52 L35.6,34.6 C36.6,31.8 38.8,30 41.8,30 L66.2,30 C69.2,30 71.4,31.8 72.4,34.6 L78,52 "
        "C80,52.6 82,54.5 82,57 L82,70 C82,72.2 80.2,74 78,74 L74,74 L74,77 C74,78.7 72.7,80 71,80 "
        "L67,80 C65.3,80 64,78.7 64,77 L64,74 L44,74 L44,77 C44,78.7 42.7,80 41,80 L37,80 "
        "C35.3,80 34,78.7 34,77 L34,74 L30,74 C27.8,74 26,72.2 26,70 L26,57 C26,54.5 28,52.6 30,52 Z "
        # windscreen
        "M38.8,50 L43.4,35.8 C43.8,34.7 44.8,34 46,34 L62,34 C63.2,34 64.2,34.7 64.6,35.8 L69.2,50 Z "
        # headlights
        "M30.5,61.5 a4.5,4.5 0 1,0 9,0 a4.5,4.5 0 1,0 -9,0 Z "
        "M68.5,61.5 a4.5,4.5 0 1,0 9,0 a4.5,4.5 0 1,0 -9,0 Z "
        # grille
        "M47.5,63 L60.5,63 C61.9,63 63,64.1 63,65.5 C63,66.9 61.9,68 60.5,68 L47.5,68 C46.1,68 45,66.9 45,65.5 C45,64.1 46.1,63 47.5,63 Z")
PULSE = "M44.5,43 L49.2,43 L51.6,38 L55.4,47.6 L58.2,40.6 L60,43 L63.5,43"
GROUP = dict(scale=0.9, ty=-1.5)  # fit the 66dp safe circle, optically centred
C0, C1 = "#16A085", "#0A5546"     # brand teal gradient (top-left -> bottom-right)

def vec_fg(color="#FFFFFF"):
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Car front with a heartbeat in the windscreen: "a doctor for your car". Holes are cut-outs,
     so this one drawable is also the themed (monochrome) icon and the notification icon. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <group android:pivotX="54" android:pivotY="54" android:scaleX="{GROUP['scale']}" android:scaleY="{GROUP['scale']}" android:translateY="{GROUP['ty']}">
        <path android:fillColor="{color}" android:fillType="evenOdd"
            android:pathData="{BODY}" />
        <path android:fillColor="#00000000" android:strokeColor="{color}" android:strokeWidth="3.2"
            android:strokeLineCap="round" android:strokeLineJoin="round"
            android:pathData="{PULSE}" />
    </group>
</vector>
'''
BG = f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="108" android:endY="108"
                android:startColor="{C0}" android:endColor="{C1}" />
        </aapt:attr>
    </path>
</vector>
'''
ADAPTIVE = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <!-- Android 13+ themed icons -->
    <monochrome android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
'''
open(f"{res}/drawable/ic_launcher_foreground.xml", "w").write(vec_fg())
open(f"{res}/drawable/ic_launcher_background.xml", "w").write(BG)
open(f"{res}/mipmap-anydpi-v26/ic_launcher.xml", "w").write(ADAPTIVE)

# Preview: masks (circle, squircle, rounded square), small sizes, themed and notification variants.
g = f'transform="translate(54 {54+GROUP["ty"]}) scale({GROUP["scale"]}) translate(-54 -54)"'
def icon(mask, bg=True, fg="#fff", bgc=None):
    m = {"circle": '<circle cx="54" cy="54" r="40"/>', "squircle": '<path d="M54,14 C86,14 94,22 94,54 C94,86 86,94 54,94 C22,94 14,86 14,54 C14,22 22,14 54,14Z"/>',
         "rounded": '<rect x="14" y="14" width="80" height="80" rx="18"/>', "none": '<rect width="108" height="108"/>'}[mask]
    back = f'<rect width="108" height="108" fill="{bgc or "url(#gr)"}"/>' if bg else ""
    return f'''<svg viewBox="14 14 80 80" xmlns="http://www.w3.org/2000/svg"><defs><linearGradient id="gr" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="{C0}"/><stop offset="1" stop-color="{C1}"/></linearGradient><clipPath id="m">{m}</clipPath></defs>
<g clip-path="url(#m)">{back}<g {g}><path fill="{fg}" fill-rule="evenodd" d="{BODY}"/><path fill="none" stroke="{fg}" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" d="{PULSE}"/></g></g></svg>'''
cells = [("Circle", icon("circle"), 160), ("Squircle", icon("squircle"), 160), ("Rounded", icon("rounded"), 160),
         ("48 px", icon("circle"), 48), ("32 px", icon("squircle"), 32),
         ("Themed (light)", icon("circle", fg="#0B5546", bgc="#CDE8DE"), 160), ("Themed (dark)", icon("circle", fg="#B1CCC2", bgc="#1D352E"), 160)]
html = "<html><body style='margin:0;background:#202124;font-family:sans-serif;color:#e8eaed'><div style='display:flex;gap:28px;padding:28px;align-items:flex-end;flex-wrap:wrap'>"
for name, svg, px in cells:
    html += f"<div style='text-align:center'><div style='width:{px}px;height:{px}px'>{svg.replace('<svg ', f'<svg width=\"{px}\" height=\"{px}\" ')}</div><div style='font-size:13px;margin-top:8px'>{name}</div></div>"
html += "<div style='text-align:center'><div style='width:48px;height:48px;background:#000;display:flex;align-items:center;justify-content:center'>" + icon("none", bg=False).replace("<svg ", "<svg width='28' height='28' ") + "</div><div style='font-size:13px;margin-top:8px'>Status bar</div></div>"
html += "</div></body></html>"
open(out, "w").write(html)
