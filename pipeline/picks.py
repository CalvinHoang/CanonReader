#!/usr/bin/env python3
"""Builds the daily picks: short, self-contained passages with a painting each.

Every pick is one or more cuts from a post already in canon.db. A cut runs from a
paragraph (optionally from a phrase inside it) to a paragraph (optionally to the end
of a phrase inside it). Nothing is reworded: the script fails if a boundary phrase or
a headline isn't in the text exactly as written. Footnote markers are dropped.

Writes app/src/main/assets/picks/picks.json and one JPEG per painting. Paintings are
public-domain works from The Met's Open Access collection or, for ids that start with
"aic-", the Art Institute of Chicago's.

    pip install pillow
    python3 pipeline/picks.py [--db canon.db] [--skip-art]
"""
import argparse, gzip, io, json, re, sqlite3, tempfile, urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "app/src/main/assets"
OUT = ASSETS / "picks"
ART_URL = "https://storage.googleapis.com/gcs-public-data--met/{}/0.jpg"
AIC_API = "https://api.artic.edu/api/v1/artworks/{}?fields=image_id,is_public_domain"
AIC_URL = "https://www.artic.edu/iiif/2/{}/full/1686,/0/default.jpg"
WIDTH, HEIGHT = 1200, 800
INSET = 0.03  # trims frame edges from the museum photographs
INSETS = {437326: 0.08}  # photographed with a colour chart beside it

# (work, seq, cuts, headline, (museum id, painting, artist, vertical focus 0..1))
# cuts: [(first paragraph, from phrase, last paragraph, to phrase)]
# Two come out each day, in this order.
Z, AP, REP = "thus-spake-zarathustra", "apology", "republic"
HUME_T, HUME_E = "a-treatise-of-human-nature", "an-enquiry-concerning-human-understanding"
VARIETIES = "the-varieties-of-religious-experience"
MONTAIGNE = "essays-montaigne"
PICKS = [
    (Z, 3, [(0, None, 22, None)],
     "Man is a rope stretched between the animal and the Superman—a rope over an abyss.",
     (436119, "The Rope Dance", "Léonard Defrance", .4)),
    ("pragmatism", 6, [(0, None, 0, None)],
     "Does the man go round the squirrel or not?",
     (436535, "Wheat Field with Cypresses", "Vincent van Gogh", .5)),

    (AP, 7, [(4, None, 6, None)],
     "I to die, and you to live. Which is better God only knows.",
     (436105, "The Death of Socrates", "Jacques Louis David", .6)),
    ("sonnets", 129, [(0, None, -1, None)],
     "My mistress’ eyes are nothing like the sun",
     (437879, "Study of a Young Woman", "Johannes Vermeer", .25)),

    (REP, 47, [(0, None, 15, None)],
     "The truth would be literally nothing but the shadows of the images.",
     (437470, "The Mouth of a Cave", "Hubert Robert", .6)),
    (HUME_T, 76, [(1, None, 2, None)],
     "I dine, I play a game of backgammon, I converse, and am merry with my friends",
     (435868, "The Card Players", "Paul Cézanne", .4)),

    (Z, 4, [(5, None, 29, None)],
     "“We have discovered happiness”—say the last men, and blink thereby.",
     (437654, "Circus Sideshow (Parade de cirque)", "Georges Seurat", .6)),
    ("macbeth", 24, [(4, None, 8, None)],
     "It is a tale told by an idiot, full of sound and fury, signifying nothing.",
     (435904, "Still Life with a Skull and a Writing Quill", "Pieter Claesz", .6)),

    (VARIETIES, 37, [(0, None, 1, None)],
     "That shape am I, I felt, potentially.",
     (441933, "Moonlight, Strandgade 30", "Vilhelm Hammershøi", .5)),
    ("the-two-gentlemen-of-verona", 5, [(1, None, 2, None)],
     "I think Crab my dog be the sourest-natured dog that lives",
     (436323, "Marie Emilie Coignet de Courson with a Dog", "Jean Honoré Fragonard", .35)),

    ("phaedrus", 13, [(12, None, 12, None)],
     "They will appear to be omniscient and will generally know nothing",
     (459088, "Saint Jerome as Scholar", "El Greco", .3)),
    ("as-you-like-it", 9, [(33, None, 34, None)],
     "All the world’s a stage, and all the men and women merely players",
     (437926, "Mezzetin", "Antoine Watteau", .45)),

    ("symposium", 4, [(5, "In the first place, let me treat", 5, "always looking for his other half.")],
     "He is always looking for his other half.",
     (435997, "The Storm", "Pierre-Auguste Cot", .15)),
    (HUME_T, 115, [(3, "We speak not strictly", 5, None)],
     "It is not contrary to reason to prefer the destruction of the whole world to the scratching of my finger.",
     (437326, "Blind Orion Searching for the Rising Sun", "Nicolas Poussin", .4)),

    ("the-merchant-of-venice", 12, [(21, None, 22, None)],
     "If you prick us, do we not bleed?",
     (435839, "Piazza San Marco", "Canaletto", .5)),
    ("on-liberty", 18, [(1, "It does seem, however,", 1, None)],
     "That so few now dare to be eccentric, marks the chief danger of the time.",
     (436532, "Self-Portrait with a Straw Hat", "Vincent van Gogh", .3)),

    (Z, 16, [(0, None, -1, None)],
     "I should only believe in a God that would know how to dance.",
     (438817, "The Dance Class", "Edgar Degas", .55)),
    ("sonnets", 72, [(0, None, -1, None)],
     "That time of year thou mayst in me behold",
     (437097, "Haystacks: Autumn", "Jean-François Millet", .5)),

    (VARIETIES, 83, [(6, None, 6, "closing of our accounts with reality.")],
     "Parted from it by the filmiest of screens, there lie potential forms of consciousness entirely different.",
     (438417, "Two Men Contemplating the Moon", "Caspar David Friedrich", .5)),
    ("the-tempest", 9, [(41, None, 41, None)],
     "We are such stuff as dreams are made on",
     (437975, "Sunset after a Storm on the Coast of Sicily", "Andreas Achenbach", .6)),

    ("autobiography", 24, [(1, "It was in the autumn of 1826", 3, None)],
     "I seemed to have nothing left to live for.",
     (439333, "Wanderer in the Storm", "Julius von Leypold", .6)),
    ("beyond-good-and-evil", 64, [(8, None, 9, None), (14, None, 17, None), (20, None, 25, None), (28, None, 29, None)],
     "If thou gaze long into an abyss, the abyss will also gaze into thee.",
     (437153, "Oedipus and the Sphinx", "Gustave Moreau", .25)),

    ("julius-caesar", 10, [(33, None, 33, None)],
     "I come to bury Caesar, not to praise him.",
     (437244, "Ancient Rome", "Giovanni Paolo Panini", .5)),
    (HUME_E, 37, [(10, None, 10, None)],
     "Commit it then to the flames: for it can contain nothing but sophistry and illusion.",
     (435908, "The Trojan Women Setting Fire to Their Fleet", "Claude Lorrain", .5)),

    ("phaedo", 8, [(2, None, 2, None)],
     "They sing and rejoice in that day more than they ever did before.",
     (436833, "Red Sunset", "Arkhyp Kuindzhi", .5)),
    (HUME_T, 72, [(3, None, 3, None)],
     "The mind is a kind of theatre",
     (436519, "Before the Mirror", "Pierre-Paul-Léon Glaize", .3)),

    ("on-liberty", 4, [(0, "Let us suppose, therefore,", 0, None)],
     "Mankind would be no more justified in silencing that one person, than he, if he had the power, would be justified in silencing mankind.",
     (436095, "The Third-Class Carriage", "Honoré Daumier", .5)),
    ("macbeth", 7, [(19, "Is this a dagger", 19, None)],
     "Is this a dagger which I see before me",
     (436575, "View of Toledo", "El Greco", .2)),

    ("richard-ii", 9, [(26, None, 26, None)],
     "Let us sit upon the ground and tell sad stories of the death of kings",
     (437090, "Charles I, King of England", "Daniël Mijtens", 0)),
    ("hamlet", 10, [(20, None, 21, None)],
     "To be, or not to be: that is the question",
     (436178, "Hamlet and His Mother", "Eugène Delacroix", .4)),

    ("paradise-lost", 1, [(2, None, 2, None)],
     "Better to reign in Hell, than serve in Heaven.",
     ("aic-12883", "Jove Casts His Thunderbolts at the Rebellious Giants", "Johann Michael Rottmayr", .3)),
    (MONTAIGNE, 143, [(1, None, 1, None)],
     "When I play with my cat who knows whether I do not make her more sport than she makes me?",
     ("aic-864", "Portrait of a Man with a Pink", "Quentin Massys", .15)),

    ("the-divine-comedy", 25, [(0, "Then of the antique flame", 0, None)],
     "Ye were not made to live like unto brutes",
     ("aic-81501", "Dante’s Bark", "after Eugène Delacroix", .5)),
    ("the-gay-science", 128, [(0, None, 0, None)],
     "Have you ever heard of the madman who on a bright morning lighted a lantern",
     ("aic-20684", "Paris Street; Rainy Day", "Gustave Caillebotte", .5)),

    ("the-odyssey", 29, [(6, None, 12, None)],
     "’tis Noman who is killing me",
     ("aic-110507", "In the Sea", "Arnold Böcklin", .3)),
    ("studies-in-pessimism", 19, [(18, None, 18, None)],
     "The need of society drives the human porcupines together",
     ("aic-109780", "Love of Winter", "George Wesley Bellows", .6)),

    ("faust", 5, [(4, None, 4, None)],
     "Two souls, alas! reside within my breast",
     ("aic-76571", "View of Cotopaxi", "Frederic Edwin Church", .5)),
    ("essays-bacon", 3, [(0, None, 0, None)],
     "Revenge is a kind of wild justice",
     ("aic-110663", "The Combat of the Giaour and Hassan", "Eugène Delacroix", .5)),

    ("antigone", 1, [(25, None, 25, None), (27, None, 27, None), (29, None, 29, None),
                     (31, None, 31, "share the thoughts of his heart.")],
     "Many wonders there be, but naught more wondrous than man",
     ("aic-889", "Barks Fleeing Before the Storm", "Jules Dupré", .5)),
    ("essays-emerson", 8, [(0, None, 1, None)],
     "A foolish consistency is the hobgoblin of little minds",
     ("aic-96559", "A Turn in the Road", "Alfred Sisley", .5)),

    ("the-iliad", 24, [(0, None, 0, "One generation grows while one decays.")],
     "Like the race of leaves Is that of humankind.",
     ("aic-876", "October Day", "Jean Charles Cazin", .5)),
    ("dialogues-concerning-natural-religion", 19, [(13, None, 16, None)],
     "Is he both able and willing? whence then is evil?",
     ("aic-57996", "The Eruption of Vesuvius", "Pierre-Jacques Volaire", .5)),

    ("doctor-faustus", 16, [(27, None, 33, None)],
     "The stars move still, time runs, the clock will strike",
     ("aic-97884", "A Glimpse into Hell, or Fear", "Elihu Vedder", .5)),
    ("utilitarianism", 2, [(0, "It is indisputable", 0, None)],
     "Better to be Socrates dissatisfied than a fool satisfied.",
     ("aic-70118", "Old Man Lighting a Pipe", "Johann Carl Loth", .1)),

    ("the-aeneid", 30, [(0, None, 0, "And those of shining worth and heav’nly race.")],
     "The gates of hell are open night and day",
     ("aic-93782", "The Death of Orpheus", "Henri Leopold Lévy", .5)),
    (MONTAIGNE, 55, [(10, None, 10, None)],
     "Because it was he, because it was I.",
     ("aic-110661", "Self-Portrait", "Frédéric Bazille", .2)),

    ("the-gay-science", 233, [(0, None, 0, None)],
     "This life, as thou livest it at present, and hast lived it, thou must live it once more",
     ("aic-56905", "Nocturne: Blue and Gold—Southampton Water", "James McNeill Whistler", .5)),
    ("paradise-lost", 58, [(3, None, 3, None)],
     "The world was all before them",
     ("aic-102227", "The Expulsion of Adam and Eve from Paradise", "Benjamin West", .5)),
]

BLOCK = re.compile(r"<(p|blockquote|h\d)[ >].*?</\1>", re.S)
NOTE_REF = re.compile(r"(?:<sup>)?(?:<a [^>]*>)?\[\d+\](?:</a>)?(?:</sup>)?")


def plain(html):
    text = re.sub(r"<br\s*/?>", " ", html)
    text = re.sub(r"<[^>]+>", "", text).replace("\u2060", "").replace("\u00a0", " ")
    return re.sub(r"\s+", " ", text).strip()


def cut_block(html, start, end, where):
    tag = re.match(r"<(\w+)", html).group(1)
    inner = html[html.index(">") + 1: html.rindex("</")]
    if end:
        assert inner.count(end) == 1, f"{where}: end phrase {end!r} found {inner.count(end)} times"
        inner = inner[: inner.index(end) + len(end)]
    speaker = ""
    if start:
        assert inner.count(start) == 1, f"{where}: start phrase {start!r} found {inner.count(start)} times"
        # Keep the speaker label when a speech is entered part-way.
        label = re.match(r"\s*<b>[^<]+</b>(?::|<br/?>)\s*", inner)
        speaker = label.group(0) if label else ""
        inner = inner[inner.index(start):]
    for t in ("i", "b"):
        assert inner.count(f"<{t}>") == inner.count(f"</{t}>"), f"{where}: cut splits a <{t}>"
    return f"<{tag}>{speaker}{inner}</{tag}>"


def passage(html, cuts, where):
    blocks = [m.group(0) for m in BLOCK.finditer(html)]
    out = []
    for first, start, last, end in cuts:
        last = last if last >= 0 else len(blocks) + last
        assert last < len(blocks), f"{where}: only {len(blocks)} paragraphs"
        for k in range(first, last + 1):
            out.append(cut_block(blocks[k], start if k == first else None, end if k == last else None, where))
    return NOTE_REF.sub("", "".join(out))


def fetch(url):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "canon-pipeline"}), timeout=60)


def art_url(art_id):
    if not str(art_id).startswith("aic-"):
        return ART_URL.format(art_id)
    with fetch(AIC_API.format(art_id[4:])) as r:
        work = json.load(r)["data"]
    assert work["is_public_domain"], art_id
    return AIC_URL.format(work["image_id"])


def art(met_id, focus):
    from PIL import Image
    with fetch(art_url(met_id)) as r:
        img = Image.open(io.BytesIO(r.read())).convert("RGB")
    w, h = img.size
    dx, dy = (round(d * INSETS.get(met_id, INSET)) for d in (w, h))
    img = img.crop((dx, dy, w - dx, h - dy))
    w, h = img.size
    ratio = WIDTH / HEIGHT
    if w / h > ratio:
        cw, ch = round(h * ratio), h
    else:
        cw, ch = w, round(w / ratio)
    x, y = (w - cw) // 2, round((h - ch) * focus)
    return img.crop((x, y, x + cw, y + ch)).resize((WIDTH, HEIGHT), Image.LANCZOS)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--db")
    ap.add_argument("--skip-art", action="store_true")
    args = ap.parse_args()
    if args.db:
        db = sqlite3.connect(args.db)
    else:
        tmp = tempfile.NamedTemporaryFile(suffix=".db")
        tmp.write(gzip.decompress((ASSETS / "canon.db.gz").read_bytes()))
        tmp.flush()
        db = sqlite3.connect(tmp.name)
    OUT.mkdir(parents=True, exist_ok=True)
    picks = []
    for n, (work, seq, cuts, hook, (met_id, painting, artist, focus)) in enumerate(PICKS):
        where = f"{n + 1} {work}:{seq}"
        row = db.execute("SELECT html FROM posts WHERE work_id=? AND work_seq=?", (work, seq)).fetchone()
        assert row, f"{where}: no such post"
        html = passage(row[0], cuts, where)
        text = plain(html)
        # Verse line breaks and sentence openings may change a capital; the words may not.
        assert hook.rstrip(".?").lower() in text.lower(), f"{where}: headline not in passage: {hook}"
        picks.append(dict(work=work, seq=seq, hook=hook, html=html, words=len(text.split()),
                          image=f"{met_id}.jpg", painting=painting, artist=artist))
        print(f"{where:52} {len(text.split()):4} words")
    (OUT / "picks.json").write_text(json.dumps(picks, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    if not args.skip_art:
        from concurrent.futures import ThreadPoolExecutor

        def save(p):
            met_id, _, _, focus = p[4]
            art(met_id, focus).save(OUT / f"{met_id}.jpg", quality=82, optimize=True, progressive=True)

        with ThreadPoolExecutor(6) as pool:
            list(pool.map(save, PICKS))
    print(f"{len(picks)} picks")


if __name__ == "__main__":
    main()
