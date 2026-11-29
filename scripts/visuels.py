#!/usr/bin/env python3
"""Visuels du README et du wiki : assemble les captures de VisuelsCaptureTest (app/build/visuels) en GIF et JPEG.

Lancement, depuis la racine du dépôt, après `./gradlew testDebugUnitTest --tests '*VisuelsCaptureTest*'` :
    python3 scripts/visuels.py
Écrit docs/animations/*.gif (images toutes les 55 ms : 50 et 60 ms alternés, le GIF compte en centièmes) et
docs/captures/*.jpg. Il faut Pillow.
"""
import os
from PIL import Image

SRC = 'app/build/visuels'
ANIM = 'docs/animations'
CAPT = 'docs/captures'
N = 40


def trim_bottom(im, bg=None, margin=40):
    """Retire le fond uni sous le contenu (écran plus haut que ce qu'il montre)."""
    px = im.load()
    bg = bg or px[2, im.height - 2]
    y = im.height - 1
    while y > 0 and all(sum(abs(a - b) for a, b in zip(px[x, y], bg)) < 12 for x in range(0, im.width, 7)):
        y -= 1
    return im.crop((0, 0, im.width, min(im.height, y + margin)))


def frames(name, bloc=False):
    fr = [Image.open(f'{SRC}/{name}/{i:03d}.png').convert('RGB') for i in range(N)]
    if bloc:
        # Le bloc de la machine, recadré au contenu (sa marge de 18 dp en bas) : la mesure peut garder la scène d'avant.
        h = trim_bottom(fr[0], margin=54).height
        fr = [f.crop((0, 0, f.width, h)) for f in fr]
    return fr


def gif(fr, out, width):
    h = round(fr[0].height * width / fr[0].width)
    fr = [f.resize((width, h), Image.LANCZOS) for f in fr]
    # Une palette commune (pas de scintillement), tirée de huit images réparties.
    m = Image.new('RGB', (width * 4, h * 2))
    for k, i in enumerate(range(0, N, N // 8)):
        m.paste(fr[i], ((k % 4) * width, (k // 4) * h))
    pal = m.quantize(colors=255, method=Image.Quantize.MEDIANCUT)
    q = [f.quantize(palette=pal, dither=Image.Dither.NONE) for f in fr]
    q[0].save(out, save_all=True, append_images=q[1:], duration=[50, 60] * (N // 2), loop=0, optimize=True, disposal=1)
    print(f'{out} {width}×{h} {os.path.getsize(out) // 1024} Ko')


def jpg(im, out, width):
    h = round(im.height * width / im.width)
    im.resize((width, h), Image.LANCZOS).save(out, 'JPEG', quality=88, optimize=True, progressive=True)
    print(f'{out} {width}×{h} {os.path.getsize(out) // 1024} Ko')


os.makedirs(ANIM, exist_ok=True)
os.makedirs(CAPT, exist_ok=True)
# Fenêtre d'infusion (écran entier, demi-taille) : les quatre étapes.
for n in ('infusion-remplissage', 'infusion-feuilles', 'infusion-service', 'infusion-prete'):
    gif(frames(n), f'{ANIM}/{n}.gif', 300)
# Les cinq familles : la chambre de chacune, côte à côte (le cercle, pris dans l'écran à demi-taille).
cercle = (95, 320, 523, 748)
fams = [frames('infusion-feuilles')] + [frames(f'famille-{k}') for k in ('noir', 'blanc', 'rooibos', 'autres')]
fams = [fams[1], fams[2], fams[0], fams[3], fams[4]]   # noir, blanc, vert, rooibos, autres
c = cercle[2] - cercle[0]
bande = []
for i in range(N):
    b = Image.new('RGB', (c * 5, c), fams[0][i].getpixel((5, 5)))
    for k, f in enumerate(fams):
        b.paste(f[i].crop(cercle), (k * c, 0))
    bande.append(b)
gif(bande, f'{ANIM}/familles.gif', 900)
# Accueil : infusion réduite et demandes de la machine (le bloc de la machine).
gif(frames('accueil-infusion', bloc=True), f'{ANIM}/accueil-infusion.gif', 480)
for n in sorted(os.listdir(SRC)):
    if n.startswith('demande-') and os.path.isdir(f'{SRC}/{n}'):
        gif(frames(n, bloc=True), f'{ANIM}/{n}.gif', 480)
# Écrans de l'app entière, parcourue comme par un utilisateur (en-tête et onglets compris).
for n in ('app-infuser', 'app-fiche', 'app-thes', 'app-modifier', 'app-machine', 'app-reglages', 'app-options'):
    jpg(Image.open(f'{SRC}/{n}.png').convert('RGB'), f'{CAPT}/{n}.jpg', 591)
jpg(Image.open(f'{SRC}/infusion-refusee.png').convert('RGB'), f'{CAPT}/infusion-refusee.jpg', 300)
# Détails découpés : « Infuser » grisé et sa raison ; la carte pour associer la machine ; les boutons Infuser et Programmer.
jpg(Image.open(f'{SRC}/app-infuser-grise.png').convert('RGB').crop((0, 920, 618, 1285)), f'{CAPT}/infuser-grise.jpg', 480)
jpg(Image.open(f'{SRC}/app-a-associer.png').convert('RGB').crop((0, 0, 618, 300)), f'{CAPT}/a-associer.jpg', 480)
jpg(Image.open(f'{SRC}/minuteur-infuser.png').convert('RGB').crop((0, 820, 618, 1030)), f'{CAPT}/infuser-programmer.jpg', 480)
# La pastille de connexion dans ses états, côte à côte (chacune découpée à sa largeur).
def pastille(name):
    im = Image.open(f'{SRC}/{name}.png').convert('RGB').crop((330, 12, 612, 92))
    bg = im.getpixel((2, 2)); px = im.load()
    xs = [x for x in range(im.width) for y in range(0, im.height, 3) if sum(abs(a - b) for a, b in zip(px[x, y], bg)) > 30]
    return im.crop((max(0, min(xs) - 8), 0, min(im.width, max(xs) + 8), im.height)), bg
pills = [pastille(n) for n in ('pastille-connectee', 'pastille-connexion', 'pastille-bluetooth-coupe')]
bande = Image.new('RGB', (sum(p.width for p, _ in pills) + 24 * 4, pills[0][0].height + 24), pills[0][1])
x = 24
for p, _ in pills:
    bande.paste(p, (x, 12)); x += p.width + 24
bande.save(f'{CAPT}/pastilles.png', optimize=True)
print(f'{CAPT}/pastilles.png {bande.width}×{bande.height}')
# Les icônes de l'app, repères du wiki.
os.makedirs('docs/icones', exist_ok=True)
for f in sorted(os.listdir(f'{SRC}/icones')):
    Image.open(f'{SRC}/icones/{f}').convert('RGBA').resize((48, 48), Image.LANCZOS).save(f'docs/icones/{f}', optimize=True)
print('docs/icones :', len(os.listdir('docs/icones')), 'icônes')
# L'icône de l'app (PNG transparent, pour l'en-tête du README).
Image.open(f'{SRC}/icone.png').convert('RGBA').resize((192, 192), Image.LANCZOS).save(f'{CAPT}/icone.png', optimize=True)
print(f'{CAPT}/icone.png 192×192')
# Images fixes : l'accueil de l'app, le bouton de mise à jour, le minuteur.
jpg(Image.open(f'{SRC}/accueil.png').convert('RGB'), f'{CAPT}/accueil.jpg', 591)
jpg(trim_bottom(Image.open(f'{SRC}/accueil-mise-a-jour.png').convert('RGB'), margin=54), f'{CAPT}/accueil-mise-a-jour.jpg', 480)
jpg(trim_bottom(Image.open(f'{SRC}/accueil-minuteur.png').convert('RGB'), margin=54), f'{CAPT}/accueil-minuteur.jpg', 480)
jpg(trim_bottom(Image.open(f'{SRC}/minuteur-programmer.png').convert('RGB')), f'{CAPT}/minuteur-programmer.jpg', 591)
