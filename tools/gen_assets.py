import os, math
from shapely.geometry import Polygon, box
from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = ROOT + '/app/src/main/res'

# ---- Reference geometry (1254 canvas) -> tight viewport (x 247-1007, y 315-927) ----
BARS_REF = [(376, 468), (515, 604), (651, 739), (787, 879)]
BARS = [(a - 247, b - 247) for a, b in BARS_REF]            # x ranges, y 0..612
W, H = 760.0, 612.0
SLASH = [(247 - 247, 702 - 315), (1007 - 247, 374 - 315), (1007 - 247, 475 - 315), (247 - 247, 801 - 315)]
assert BARS == [(129, 221), (268, 357), (404, 492), (540, 632)], BARS
assert SLASH == [(0, 387), (760, 59), (760, 160), (0, 486)], SLASH

ORANGE, WHITE, BLACK = '#FFFF5016', '#FFFFFFFF', '#FF000000'
CX, CY = W / 2, H / 2   # centre of the mark's bounding box, so the logo sits dead centre
R = max(math.hypot(x - CX, y - CY) for x, y in SLASH + [(a, 0) for a, _ in BARS] + [(b, H) for _, b in BARS])
print('enclosing radius', R)

def n(v):
    s = ('%.3f' % v).rstrip('0').rstrip('.')
    return '0' if s in ('-0', '') else s

def ring(pts):
    return 'M' + ' L'.join('%s,%s' % (n(x), n(y)) for x, y in pts) + ' Z'

def rect_path(x0, y0, x1, y1):
    return ring([(x0, y0), (x1, y0), (x1, y1), (x0, y1)])

SLASH_PATH = ring(SLASH)
BAR_PATHS = [rect_path(a, 0, b, H) for a, b in BARS]

# ---- Single colour silhouette: bars cut around the slash by a gap ----
GAP = 30.0
gv = GAP * math.sqrt(1 + (328 / 760) ** 2)
gap_poly = Polygon([(-10, 387 - gv + 10 * 328 / 760), (770, 59 - gv - 10 * 328 / 760), (770, 160 + gv - 10 * 328 / 760), (-10, 486 + gv + 10 * 328 / 760)])
pieces = []
for a, b in BARS:
    d = box(a, 0, b, H).difference(gap_poly)
    geoms = list(d.geoms) if hasattr(d, 'geoms') else [d]
    pieces += [g for g in geoms if g.area > 1]
pieces.append(Polygon(SLASH))
def poly_path(p):
    pts = list(p.exterior.coords)[:-1]
    return ring(pts)
SILHOUETTE = ' '.join(poly_path(p) for p in pieces)

def write(path, text):
    full = os.path.join(RES, path)
    os.makedirs(os.path.dirname(full), exist_ok=True)
    open(full, 'w').write(text)

XMLNS = 'xmlns:android="http://schemas.android.com/apk/res/android"'

def group_open(s, cx_target, cy_target, name=None):
    tx = cx_target - CX * s
    ty = cy_target - CY * s
    nm = ' android:name="%s"' % name if name else ''
    f = lambda v: ('%.6f' % v).rstrip('0').rstrip('.')
    return '<group%s android:translateX="%s" android:translateY="%s" android:scaleX="%s" android:scaleY="%s">' % (nm, f(tx), f(ty), f(s), f(s))

def color_paths(indent='        '):
    out = []
    for p in BAR_PATHS:
        out.append('%s<path android:fillColor="%s" android:pathData="%s" />' % (indent, WHITE, p))
    out.append('%s<path android:fillColor="%s" android:pathData="%s" />' % (indent, ORANGE, SLASH_PATH))
    return '\n'.join(out)

# 1. Launcher foreground (108dp; circle masks show radius 36dp, the slash tips stay just inside at 35.5dp)
s_launch = 35.5 / R
write('drawable/ic_launcher_foreground.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    {group_open(s_launch, 54, 54)}
{color_paths()}
    </group>
</vector>
''')

# 2. Monochrome (Android 13 themed icon): same shape, single colour, slash separated by a gap
write('drawable/ic_launcher_monochrome.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    {group_open(s_launch, 54, 54)}
        <path android:fillColor="{BLACK}" android:pathData="{SILHOUETTE}" />
    </group>
</vector>
''')

# 3. Status bar icon: flat white silhouette, 24dp
s_stat = 20.0 / W
write('drawable/ic_stat_tally.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
    {group_open(s_stat, 12, 12)}
        <path android:fillColor="#FFFFFFFF" android:pathData="{SILHOUETTE}" />
    </group>
</vector>
''')

# 4. The logo as a tight-viewport vector (brand colours, transparent background)
write('drawable/ic_tally_logo.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="76dp"
    android:height="61.2dp"
    android:viewportWidth="760"
    android:viewportHeight="612">
{color_paths('    ')}
</vector>
''')

# 5. Notification large icon (colour, black tile)
s_big = 124.0 / W
write('drawable/ic_notif_large.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="96dp"
    android:height="96dp"
    android:viewportWidth="192"
    android:viewportHeight="192">
    <path android:fillColor="{BLACK}" android:pathData="M0,0 L192,0 L192,192 L0,192 Z" />
    {group_open(s_big, 96, 96)}
{color_paths()}
    </group>
</vector>
''')

# 6. Splash: static (API < 31 fallback) and animated vector (Android 12+)
s_splash = 76.0 / R   # inside the 160dp circle that the system masks a 240dp splash icon to
write('drawable/ic_splash_logo.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="240dp"
    android:height="240dp"
    android:viewportWidth="240"
    android:viewportHeight="240">
    {group_open(s_splash, 120, 120)}
{color_paths()}
    </group>
</vector>
''')

bar_groups = []
for i, (a, b) in enumerate(BARS):
    bar_groups.append(f'''            <group android:name="bar{i}" android:pivotX="{n((a + b) / 2)}" android:pivotY="{n(H)}" android:scaleY="0">
                <path android:fillColor="{WHITE}" android:pathData="{BAR_PATHS[i]}" />
            </group>''')
# The slash enters from the upper right: a clip edge (perpendicular to the slash) sweeps right to left.
CLIP_FROM = 'M760,0 L1400,0 L1400,612 L1024,612 Z'
CLIP_TO = 'M-300,0 L1400,0 L1400,612 L-36,612 Z'
write('drawable/vd_splash_logo.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<vector {XMLNS}
    android:width="240dp"
    android:height="240dp"
    android:viewportWidth="240"
    android:viewportHeight="240">
    {group_open(s_splash, 120, 120, 'logo')}
        <group android:name="settle" android:pivotX="{n(CX)}" android:pivotY="{n(CY)}">
{chr(10).join(bar_groups)}
            <group android:name="slash">
                <clip-path android:name="slashClip" android:pathData="{CLIP_FROM}" />
                <path android:fillColor="{ORANGE}" android:pathData="{SLASH_PATH}" />
            </group>
        </group>
    </group>
</vector>
''')

targets = []
for i in range(4):
    targets.append(f'''    <target android:name="bar{i}">
        <aapt:attr name="android:animation">
            <objectAnimator
                android:duration="280"
                android:interpolator="@android:interpolator/decelerate_cubic"
                android:propertyName="scaleY"
                android:startOffset="{70 * i}"
                android:valueFrom="0"
                android:valueTo="1"
                android:valueType="floatType" />
        </aapt:attr>
    </target>''')
targets.append(f'''    <target android:name="slashClip">
        <aapt:attr name="android:animation">
            <objectAnimator
                android:duration="300"
                android:interpolator="@android:interpolator/fast_out_slow_in"
                android:propertyName="pathData"
                android:startOffset="380"
                android:valueFrom="{CLIP_FROM}"
                android:valueTo="{CLIP_TO}"
                android:valueType="pathType" />
        </aapt:attr>
    </target>''')
def holder(prop):
    return f'''                <propertyValuesHolder android:propertyName="{prop}">
                    <keyframe android:fraction="0" android:value="1" />
                    <keyframe android:fraction="0.5" android:value="1.05" />
                    <keyframe android:fraction="1" android:value="1" />
                </propertyValuesHolder>'''
targets.append(f'''    <target android:name="settle">
        <aapt:attr name="android:animation">
            <objectAnimator
                android:duration="200"
                android:startOffset="680">
{holder('scaleX')}
{holder('scaleY')}
            </objectAnimator>
        </aapt:attr>
    </target>''')
write('drawable/avd_splash.xml', f'''<?xml version="1.0" encoding="utf-8"?>
<animated-vector {XMLNS}
    xmlns:aapt="http://schemas.android.com/aapt"
    android:drawable="@drawable/vd_splash_logo">
{chr(10).join(targets)}
</animated-vector>
''')

# 7. Adaptive icon XMLs
adaptive = f'''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon {XMLNS}>
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
'''
write('mipmap-anydpi-v26/ic_launcher.xml', adaptive)
write('mipmap-anydpi-v26/ic_launcher_round.xml', adaptive)

# 8. Raster fallbacks: legacy launcher icons and the Play 512px asset
def render(size, kind, ratio):
    SS = 4
    S = size * SS
    img = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if kind == 'round':
        d.ellipse([0, 0, S - 1, S - 1], fill=(0, 0, 0, 255))
    elif kind == 'rounded':
        d.rounded_rectangle([0, 0, S - 1, S - 1], radius=int(S * 0.22), fill=(0, 0, 0, 255))
    else:
        d.rectangle([0, 0, S, S], fill=(0, 0, 0, 255))
    s = (ratio * S) / R
    def tf(x, y):
        return (S / 2 + (x - CX) * s, S / 2 + (y - CY) * s)
    for a, b in BARS:
        d.polygon([tf(a, 0), tf(b, 0), tf(b, H), tf(a, H)], fill=(255, 255, 255, 255))
    d.polygon([tf(x, y) for x, y in SLASH], fill=(255, 80, 22, 255))
    return img.resize((size, size), Image.LANCZOS)

dens = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
for k, px in dens.items():
    for name, kind in (('ic_launcher', 'rounded'), ('ic_launcher_round', 'round')):
        p = os.path.join(RES, 'mipmap-%s' % k, name + '.png')
        os.makedirs(os.path.dirname(p), exist_ok=True)
        render(px, kind, 0.40).save(p, optimize=True)
os.makedirs(ROOT + '/branding', exist_ok=True)
render(512, 'square', 0.36).save(ROOT + '/branding/play-store-512.png', optimize=True)
print('done')
