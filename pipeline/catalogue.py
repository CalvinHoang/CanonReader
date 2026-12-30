"""
Authors and works added after the first release (posts 2,498 onwards).

The first release's works are listed in build.py. Everything here is appended to them,
batch by batch, so the ids of posts people have saved or read never move.
"""
import re

from build import Heading, roman_to_int
from gutenberg import title_case

# --- Standard Ebooks ---------------------------------------------------------------------

SOPHOCLES = [("ajax", "Ajax"), ("antigone", "Antigone"), ("the-trachiniae", "The Trachiniae"),
             ("oedipus-rex", "Oedipus Rex"), ("electra", "Electra"), ("philoctetes", "Philoctetes"),
             ("oedipus-at-colonus", "Oedipus at Colonus")]

SE_BOOKS = [
    # repo, author, work id, title, year (None: ancient), translator
    ("homer_the-iliad_william-cullen-bryant", "homer", "the-iliad", "The Iliad", None, "William Cullen Bryant"),
    ("homer_the-odyssey_william-cullen-bryant", "homer", "the-odyssey", "The Odyssey", None, "William Cullen Bryant"),
    *[(f"sophocles_{w}_francis-storr", "sophocles", w, t, None, "Francis Storr") for w, t in SOPHOCLES],
    ("virgil_the-aeneid_john-dryden", "virgil", "the-aeneid", "The Aeneid", None, "John Dryden"),
    ("dante-alighieri_the-divine-comedy_henry-wadsworth-longfellow", "dante", "the-divine-comedy",
     "The Divine Comedy", 1321, "Henry Wadsworth Longfellow"),
    ("christopher-marlowe_the-tragical-history-of-doctor-faustus", "marlowe", "doctor-faustus",
     "Doctor Faustus", 1592, None),
    ("john-milton_paradise-lost", "milton", "paradise-lost", "Paradise Lost", 1667, None),
    ("david-hume_an-enquiry-concerning-the-principles-of-morals", "hume",
     "an-enquiry-concerning-the-principles-of-morals", "An Enquiry Concerning the Principles of Morals", 1751, None),
    ("ralph-waldo-emerson_essays", "emerson", "essays-emerson", "Essays", 1841, None),
    # from here on, chapters are kept whole
    ("miguel-de-cervantes-saavedra_don-quixote_john-ormsby", "cervantes", "don-quixote", "Don Quixote", 1605, "John Ormsby"),
    ("jonathan-swift_gullivers-travels", "swift", "gullivers-travels", "Gulliver’s Travels", 1726, None),
    ("maria-edgeworth_castle-rackrent", "edgeworth", "castle-rackrent", "Castle Rackrent", 1800, None),
    ("herman-melville_moby-dick", "melville", "moby-dick", "Moby-Dick", 1851, None),
    ("charles-dickens_bleak-house", "dickens", "bleak-house", "Bleak House", 1853, None),
    ("leo-tolstoy_war-and-peace_louise-maude_aylmer-maude", "tolstoy", "war-and-peace", "War and Peace", 1869,
     "Louise and Aylmer Maude"),
    ("leo-tolstoy_anna-karenina_constance-garnett", "tolstoy", "anna-karenina", "Anna Karenina", 1878, "Constance Garnett"),
    ("marcel-proust_in-search-of-lost-time_c-k-scott-moncrieff", "proust", "in-search-of-lost-time",
     "In Search of Lost Time", 1913, "C. K. Scott Moncrieff"),
    ("james-joyce_ulysses", "joyce", "ulysses", "Ulysses", 1922, None),
]

# Ulysses is printed without chapter titles. These are the names Joyce used for the episodes himself.
CHAPTER_NAMES = {"ulysses": [
    "Telemachus", "Nestor", "Proteus", "Calypso", "Lotus Eaters", "Hades", "Aeolus", "Lestrygonians",
    "Scylla and Charybdis", "Wandering Rocks", "Sirens", "Cyclops", "Nausicaa", "Oxen of the Sun", "Circe",
    "Eumaeus", "Ithaca", "Penelope"]}

# --- Project Gutenberg --------------------------------------------------------------------


def numeral(text):
    return re.fullmatch(r"(\d+|[IVXL]+)\.?", text)


def aphorisms(sections, skip=(), start=None):
    """Nietzsche's books: named divisions (depth 0) holding numbered sections (depth 1)."""
    def heading(level, text, st):
        key = text.strip(" .").lower()
        if key in skip:
            st["on"] = False
            return "skip"
        if key in sections:
            st["on"] = True
            v = sections[key]
            return (0, v) if v else None
        m = numeral(text)
        if m and st.get("on"):
            n = m.group(1)
            return 1, Heading(ordinal=str(roman_to_int(n) or n) if not n.isdigit() else n)
        return None if st.get("on") else "skip"
    return heading


def named_aphorisms(units):
    """“The Thinker.—He is a thinker…”: the opening phrase is the author's own title."""
    for u in units:
        h = u.path[-1][1]
        if not (h.ordinal and not h.title) or u.total < 80 or not u.plain:
            continue
        m = re.match(r"(.{3,70}?[.!?”])\s?—", u.plain[0])
        if m and len(m.group(1).split()) <= 11:
            h.ordinal, h.title = f"§{h.ordinal}", m.group(1).rstrip(".")
    return units


def drop_printed_title(units):
    """The chapter's title is printed as its first line; it is already the heading."""
    for u in units:
        if u.plain[0].strip(" .").lower() == u.path[-1][1].title.lower():
            del u.blocks[0], u.plain[0], u.words[0]
    return units


def H(title="", label="", ordinal=""):
    return Heading(label=label, ordinal=ordinal, title=title)


def dialogues(level, text, st):
    if text == "PAMPHILUS TO HERMIPPUS":
        return 0, H("Pamphilus to Hermippus")
    m = re.fullmatch(r"PART (\d+)", text)
    return (0, H("", "Part", m.group(1))) if m else "skip"


def hume_essays(level, text, st):
    if level == 3 and text not in ("By", "Essays") and not text.startswith("Biographical"):
        return 0, H(title_case(text))
    return "skip"


# Two of the volume's essays are in the 1741 collection, and one is a section of the second Enquiry.
DISCOURSES_ELSEWHERE = {"THAT POLITICS MAY BE REDUCED TO A SCIENCE.", "OF THE FIRST PRINCIPLES OF GOVERNMENT.",
                        "OF POLITICAL SOCIETY."}


def discourses(level, text, st):
    if level == 2 and text.startswith(("OF ", "IDEA OF")) and text not in DISCOURSES_ELSEWHERE:
        return 0, H(title_case(text))
    return "skip"


UTILITARIANISM = {"I": "General Remarks", "II": "What Utilitarianism Is",
                  "III": "Of the Ultimate Sanction of the Principle of Utility",
                  "IV": "Of What Sort of Proof the Principle of Utility Is Susceptible",
                  "V": "On the Connexion Between Justice and Utility"}


def utilitarianism(level, text, st):
    m = re.fullmatch(r"CHAPTER ([IV]+)\.", text)
    return (0, H(UTILITARIANISM[m.group(1)], "Chapter", m.group(1))) if m else "skip"


def montaigne(level, text, st):
    m = re.match(r"CHAPTER ([IVXL]+)\.?\s*—+\s*(.*)", text)
    if text.startswith("BOOK THE") or not m:
        return "skip" if level < 3 or not st.get("book") else None
    if m.group(1) == "I":
        st["book"] = st.get("book", 0) + 1
    return 0, H(title_case(m.group(2)), f"Book {'I' * st['book']}, Chapter", m.group(1))


FAUST = ["Night", "Before the City-Gate", "The Study", "The Study", "Auerbach’s Cellar in Leipzig", "Witches’ Kitchen",
         "Street", "Evening", "Promenade", "The Neighbour’s House", "Street", "Garden", "A Garden-Arbour",
         "Forest and Cavern", "Margaret’s Room", "Martha’s Garden", "At the Fountain", "Donjon", "Night",
         "Cathedral", "Walpurgis-Night", "Oberon and Titania’s Golden Wedding", "Dreary Day", "Night", "Dungeon"]


def faust(level, text, st):
    if level != 2:
        return None if st.get("on") else "skip"
    front = {"DEDICATION": "Dedication", "PRELUDE AT THE THEATRE": "Prelude at the Theatre",
             "PROLOGUE IN HEAVEN": "Prologue in Heaven"}
    if text in front:
        st["on"] = True
        return 0, H(front[text])
    n = roman_to_int(text) if numeral(text) else None
    if n:
        st["on"] = True
        return 0, H(FAUST[n - 1], "Scene", text)
    return "skip"


SPEAKER = re.compile(r"^([A-ZÀ-ÞŒÆ][A-ZÀ-ÞŒÆ’' .,\-—]*[A-Z.])\s*((?:\(.*\))?)$")


def names(h):
    """FAUST -> Faust, leaving tags alone."""
    return "".join(x if x.startswith("<") else x.title().replace("’S", "’s") for x in re.split(r"(<[^>]+>)", h))


def faust_speeches(units):
    """Names stand on their own line in this edition; set them the way the other plays are set."""
    for u in units:
        head = u.path[-1][1]
        blocks, plain, words = [], [], []
        name = None
        for k, (b, p, w) in enumerate(zip(u.blocks, u.plain, u.words)):
            m = SPEAKER.match(p)
            if m and len(p) < 90:
                if k == 0 and head.label:      # the scene's own title
                    continue
                if name:
                    blocks.append(name[0]); plain.append(name[1]); words.append(name[2])
                inner = b[3:-4]
                cut = inner.find("(")
                who, rest = (inner, "") if cut < 0 else (inner[:cut], inner[cut:])
                # keep a tag that opened just before the bracket with the direction, not the name
                tag = re.search(r"((?:<i>)*)\s*$", who)
                who, rest = names(who[:tag.start()].strip()), tag.group(1) + rest
                name = (f"<p><b>{who}</b>" + (f" {rest}" if rest else "") + "</p>", p, w)
                continue
            if name:
                b = name[0][:-4] + "<br/>" + (b[3:] if b.startswith("<p>") else b)
                p, w, name = f"{name[1]} {p}", w + name[2], None
            blocks.append(b); plain.append(p); words.append(w)
        if name:
            blocks.append(name[0]); plain.append(name[1]); words.append(name[2])
        u.blocks, u.plain, u.words = blocks, plain, words
        if head.label or head.title.startswith("Pr"):
            u.kind = "drama"
    return units


def birth_of_tragedy(level, text, st):
    t = text.strip(".")
    if t == "AN ATTEMPT AT SELF-CRITICISM":
        st["on"] = True
        return 0, H("An Attempt at Self-Criticism")
    if t == "FOREWORD TO RICHARD WAGNER":
        return 0, H("Foreword to Richard Wagner")
    if text == "THE BIRTH OF TRAGEDY.":
        st["main"] = True
        return None
    if t in ("APPENDIX", "TRANSLATOR’S NOTE") or not st.get("on"):
        st["on"] = False
        return "skip"
    m = numeral(text)
    if m:
        n = m.group(1) if m.group(1).isdigit() else str(roman_to_int(m.group(1)))
        return (0 if st.get("main") else 1), H(ordinal=n)
    return None


def untimely(level, text, st):
    if level == 3 and text.startswith(("THE USE AND ABUSE OF HISTORY.", "SCHOPENHAUER AS EDUCATOR.")):
        st["on"] = True
        return 0, H(title_case(text))
    if not st.get("on"):
        return "skip"
    if text == "PREFACE.":
        return 1, H("Preface")
    m = numeral(text)
    return (1, H(ordinal=m.group(1))) if m else "skip"


def antichrist(level, text, st):
    if text == "PREFACE":
        return 0, H("Preface")
    m = numeral(text)
    return (0, H(ordinal=m.group(1))) if m else ("skip" if text != "THE ANTICHRIST" else None)


RHYMES = "Jest, Ruse and Revenge: A Prelude in Rhyme"
GAY = {"preface to the second edition": H("Preface to the Second Edition"),
       "jest, ruse and revenge. a prelude in rhyme": H(RHYMES),
       "book first": H("Book First"), "book second": H("Book Second"), "book third": H("Book Third"),
       "book fourth sanctus januarius": H("Book Fourth: Sanctus Januarius"),
       "book fifth we fearless ones": H("Book Fifth: We Fearless Ones"),
       "appendix songs of prince free-as-a-bird": H("Appendix: Songs of Prince Free-as-a-Bird")}
_gay = aphorisms(GAY, {"footnotes:", "transcriber’s note", "contents", "editorial note"})


def gay_science(level, text, st):
    key = text.strip(" .").lower()
    if key.startswith("appendix"):
        st["songs"] = True
    elif st.get("songs") and key not in ("footnotes:", "transcriber’s note"):
        name, _, rest = text.partition(" (")
        return 1, H(title_case(name).strip("“”.") + (f" ({rest.rstrip('.')}" if rest else ""))
    if text == "1. Invitation.":
        return 1, H(ordinal="1")
    return _gay(level, text, st)


def bacon(level, text, st):
    if level == 2:
        st["essays"] = text in ("ESSAYS.", "APPENDIX TO ESSAYS.")
        return "skip"
    if text.startswith("I.—CASSANDRA") or "WISDOM OF THE ANCIENTS" in text:
        st["essays"] = False
    if not st.get("essays"):
        return "skip"
    m = re.match(r"([IVXL]+)\.—(.*)", text)
    if m:
        if "FRAGMENT" in text:
            st["essays"] = False               # the rest of the appendix is not from the Essays
            return 0, H("A Fragment of an Essay of Fame")
        return 0, H(title_case(m.group(2)), "", m.group(1))
    return "skip"


def schopenhauer(**titles):
    """The plain-text volumes: only the listed headings open an essay."""
    def make(mapping, skip=()):
        def heading(level, text, st):
            key = re.sub(r"—SECTION (\d+)", "", text).strip(" .,")
            sec = re.search(r"SECTION (\d+)", text)
            if key in mapping and (text[-1] in ".,0123456789" or key == "CONTENTS"):
                st["on"] = True
                v = mapping[key]
                if v is None:
                    return "skip"
                if sec:
                    st["next"] = sec.group(1)
                    v = H(v, "", "") if isinstance(v, str) else v
                return 0, (H(v) if isinstance(v, str) else v)
            if not st.get("on"):
                return "skip"
            if sec:
                return 1, H("", "Section", sec.group(1))
            m = numeral(text)
            if m and st.get("on"):
                st["n"] = st.get("n", 0) + 1
                return 1, H(f"Stratagem {roman(st['n'])}")
            return None
        return heading
    return make(titles.pop("mapping"))


def roman(n):
    out = ""
    for v, s in ((10, "X"), (9, "IX"), (5, "V"), (4, "IV"), (1, "I")):
        while n >= v:
            out, n = out + s, n - v
    return out


def njal(level, text, st):
    m = re.fullmatch(r"CHAPTER ([IVXLC]+)\.?", text)
    if m:
        st["chapter"] = m.group(1)
        return None
    if level == 3 and st.get("chapter") and text != "FOOTNOTES:":
        return 0, H(title_case(text), "Chapter", st.pop("chapter"))
    return None if level == 4 else "skip"


def maxims(level, text, st):
    parts = {"REFLECTIONS; OR, SENTENCES AND MORAL MAXIMS": "Maxims", "THE FIRST SUPPLEMENT": "First Supplement",
             "SECOND SUPPLEMENT.": "Second Supplement", "THIRD SUPPLEMENT": "Third Supplement"}
    if text in parts:
        return 0, H(parts[text])
    if text.startswith("REFLECTIONS ON VARIOUS"):
        st["essays"] = True
        return 0, H("Reflections on Various Subjects")
    if st.get("essays") and level == 3:
        n, _, title = text.partition(". ")
        return 1, H(title.strip("."), "", n)
    if text.startswith("REFLECTIONS, EXTRACTED"):
        return None
    return "text" if text.startswith("Our virtues") else "skip"


def one_maxim_each(units):
    """A unit to a maxim, without the translators' comments and parallels printed between them."""
    out = []
    for u in units:
        if len(u.path) > 1:
            out.append(u)
            continue
        epigraph = None
        for b, p in zip(u.blocks, u.plain):
            if b.startswith("<h4>"):
                epigraph = b
            m = re.match(r"(\d+|[IVXLC]+|4ll)\.\s?—\s*", p)
            if not m:
                continue
            b = re.sub(r"\s*\[.*", "</p>", b, flags=re.S)
            b = re.sub(r"[{}*]", "", b).replace(m.group(), "", 1)
            p = re.sub(r"[{}*]", "", re.sub(r"\s*\[.*", "", p, flags=re.S))[m.end():]
            v = type(u)(path=[*u.path, (f"{u.path[0][0]}-{m.group(1)}", H(ordinal=m.group(1).replace("l", "1")))],
                        blocks=[b], plain=[p], words=[len(p.split())])
            if epigraph:
                v.blocks.insert(0, f"<p><i>{epigraph[4:-5]}</i></p>"); v.plain.insert(0, ""); v.words.insert(0, 0)
                epigraph = None
            out.append(v)
    return out


def life_is_a_dream(level, text, st):
    n = text.strip(".").split()[-1]
    if level == 1:
        return 0, H("", "Act", {"FIRST": "I", "SECOND": "II", "THIRD": "III"}[n])
    return 1, H("", "Scene", n)


def religio_medici(level, text, st):
    if text == "RELIGIO MEDICI":
        st["on"] = True
        return 0, H("The First Part")
    if text == "TO THE READER" and not st.get("on"):
        return 0, H("To the Reader")
    if text == "THE SECOND PART" and st.get("on"):
        return 0, H("The Second Part")
    return "skip"


def browne_sections(units):
    """A unit to each of Browne's numbered sections, which the edition prints as "SECT.12"."""
    out = []
    for u in units:
        now = u
        if not any(re.match(r"SECT\.", p, re.I) for p in u.plain):
            if u.path[0][1].title == "To the Reader":
                out = [u]                      # the one just before the text; others belong to other works
            continue
        for b, p, w in zip(u.blocks, u.plain, u.words):
            m = re.fullmatch(r"SECT\. ?(\d+)", p, re.I)
            if m:
                now = type(u)(path=[*u.path, (f"{u.path[0][0]}-{m.group(1)}", H(ordinal=m.group(1)))])
                out.append(now)
            elif p == "FINIS":
                break
            else:
                now.blocks.append(b); now.plain.append(p); now.words.append(w)
                now.notes += [n for n in u.notes if f"[{n[0]}]" in b and n not in now.notes]
    return out


def without_next_title_page(units):
    """Urn Burial was printed with The Garden of Cyrus, whose title page follows its last line."""
    last = units[-1]
    end = last.plain.index("THE GARDEN OF CYRUS") if "THE GARDEN OF CYRUS" in last.plain else len(last.plain)
    del last.blocks[end:], last.plain[end:], last.words[end:]
    return units


def urn_burial(level, text, st):
    if text == "TO MY WORTHY AND HONOURED FRIEND" and not st.get("dedicated"):
        st["dedicated"] = True
        return 0, H("To My Worthy and Honoured Friend Thomas Le Gros")
    if text.startswith("HYDRIOTAPHIA: URNE"):
        st["on"] = True
        return None
    m = re.fullmatch(r"CHAPTER ([IV]+)", text)
    if m and st.get("on"):
        return 0, H("", "Chapter", m.group(1))
    st["on"] = False
    return "skip"


def lost_lady(level, text, st):
    m = re.fullmatch(r"PART (ONE|TWO)", text)
    if m:
        st["on"] = True
        return 0, H(f"Part {m.group(1).title()}")
    return (1, H("", "Chapter", text)) if st.get("on") and numeral(text) else "skip"


SAUNDERS = "T. Bailey Saunders"

PG_BOOKS = [
    dict(number=3600, author="montaigne", id="essays-montaigne", title="Essays", year=1580,
         translator="Charles Cotton", heading=montaigne, inline_notes=True, restore=True),
    dict(number=56463, author="bacon", id="essays-bacon", title="Essays", year=1625, translator=None, heading=bacon),
    dict(number=36120, author="hume", id="essays-moral-and-political", title="Essays, Moral and Political", year=1741,
         translator=None, heading=hume_essays),
    dict(number=59792, author="hume", id="political-discourses", title="Political Discourses", year=1752,
         translator=None, heading=discourses),
    dict(number=4583, author="hume", id="dialogues-concerning-natural-religion",
         title="Dialogues Concerning Natural Religion", year=1779, translator=None, heading=dialogues),
    dict(number=14591, author="goethe", id="faust", title="Faust, Part One", year=1808, translator="Bayard Taylor",
         heading=faust, finish=faust_speeches),
    dict(number=10741, author="schopenhauer", id="the-wisdom-of-life", title="The Wisdom of Life", year=1851,
         translator=SAUNDERS, text=True, heading=schopenhauer(mapping={
             "CONTENTS": None, "INTRODUCTION": "Introduction", "DIVISION OF THE SUBJECT": "Division of the Subject",
             "PERSONALITY, OR WHAT A MAN IS": "Personality, or What a Man Is",
             "PROPERTY, OR WHAT A MAN HAS": "Property, or What a Man Has",
             "POSITION, OR A MAN’S PLACE IN THE ESTIMATION OF OTHERS":
                 "Position, or a Man’s Place in the Estimation of Others"})),
    dict(number=10715, author="schopenhauer", id="counsels-and-maxims", title="Counsels and Maxims", year=1851,
         translator=SAUNDERS, text=True, heading=schopenhauer(mapping={
             "CONTENTS": None, "INTRODUCTION": "Introduction", "GENERAL RULES": "General Rules",
             "OUR RELATION TO OURSELVES": "Our Relation to Ourselves", "OUR RELATION TO OTHERS": "Our Relation to Others",
             "WORLDLY FORTUNE": "Worldly Fortune", "THE AGES OF LIFE": "The Ages of Life"})),
    *[dict(number=n, author="schopenhauer", id=i, title=t, year=1851, translator=SAUNDERS, text=True,
           heading=schopenhauer(mapping={"CONTENTS": None, **{k: title_case(k) for k in keys}}))
      for n, i, t, keys in [
          (10732, "studies-in-pessimism", "Studies in Pessimism",
           ["ON THE SUFFERINGS OF THE WORLD", "THE VANITY OF EXISTENCE", "ON SUICIDE", "IMMORTALITY: A DIALOGUE",
            "PSYCHOLOGICAL OBSERVATIONS", "ON EDUCATION", "OF WOMEN", "ON NOISE", "A FEW PARABLES"]),
          (10833, "religion-a-dialogue", "Religion: A Dialogue, and Other Essays",
           ["RELIGION", "A FEW WORDS ON PANTHEISM", "ON BOOKS AND READING", "PHYSIOGNOMY",
            "PSYCHOLOGICAL OBSERVATIONS", "THE CHRISTIAN SYSTEM"]),
          (10714, "the-art-of-literature", "The Art of Literature",
           ["ON AUTHORSHIP", "ON STYLE", "ON THE STUDY OF LATIN", "ON MEN OF LEARNING", "ON THINKING FOR ONESELF",
            "ON SOME FORMS OF LITERATURE", "ON CRITICISM", "ON REPUTATION", "ON GENIUS"]),
          (10731, "the-art-of-controversy", "The Art of Controversy",
           ["PRELIMINARY: LOGIC AND DIALECTIC", "THE BASIS OF ALL DIALECTIC", "STRATAGEMS",
            "ON THE COMPARATIVE PLACE OF INTEREST AND BEAUTY IN WORKS OF ART", "PSYCHOLOGICAL OBSERVATIONS",
            "ON THE WISDOM OF LIFE: APHORISMS", "GENIUS AND VIRTUE"]),
          (10739, "on-human-nature", "On Human Nature",
           ["HUMAN NATURE", "GOVERNMENT", "FREE-WILL AND FATALISM", "CHARACTER", "MORAL INSTINCT",
            "ETHICAL REFLECTIONS"])]],
    dict(number=11224, author="mill", id="utilitarianism", title="Utilitarianism", year=1861, translator=None,
         heading=utilitarianism, finish=drop_printed_title),
    dict(number=51356, author="nietzsche", id="the-birth-of-tragedy", title="The Birth of Tragedy", year=1872,
         translator="William A. Haussmann", heading=birth_of_tragedy,
         slips=[(",mdash;", "—"), ("objiects", "objects"),
                # marks for notes the edition doesn't have
                ("Mothers of Being,[20]", "Mothers of Being,"), ("Wehe</i>[21]", "Wehe</i>")]),
    dict(number=38226, author="nietzsche", id="thoughts-out-of-season", title="Thoughts Out of Season, Part II", year=1874,
         translator="Adrian Collins", heading=untimely),
    dict(number=51935, author="nietzsche", id="human-all-too-human", title="Human, All Too Human", year=1878,
         translator="Helen Zimmern", finish=named_aphorisms, heading=None),
    dict(number=37841, author="nietzsche", id="human-all-too-human-ii", title="Human, All Too Human, Part II", year=1879,
         translator="Paul V. Cohn", finish=named_aphorisms, heading=aphorisms({
             "preface": H("Preface"), "part i. miscellaneous maxims and opinions": H("Miscellaneous Maxims and Opinions"),
             "part ii. the wanderer and his shadow": H("The Wanderer and His Shadow")},
             {"footnotes", "contents", "translator’s introduction"})),
    dict(number=39955, author="nietzsche", id="the-dawn-of-day", title="The Dawn of Day", year=1881,
         translator="J. M. Kennedy", finish=named_aphorisms, heading=aphorisms({
             "author’s preface": H("Author’s Preface"), **{f"book {n}": H(f"Book {n.upper()}") for n in ("i", "ii", "iii", "iv", "v")}},
             {"footnotes", "contents", "introduction"})),
    dict(number=52881, author="nietzsche", id="the-gay-science", title="The Gay Science", year=1882,
         translator="Thomas Common", finish=named_aphorisms, heading=gay_science),
    dict(number=19322, author="nietzsche", id="the-antichrist", title="The Antichrist", year=1888,
         translator="H. L. Mencken", heading=antichrist),
    # from here on, chapters are kept whole
    dict(number=17919, author="sagas", id="the-story-of-burnt-njal", title="The Story of Burnt Njal", year=1280,
         translator="George Webbe Dasent", heading=njal),
    dict(number=6363, author="calderon", id="life-is-a-dream", title="Life Is a Dream", year=1635,
         translator="Denis Florence MacCarthy", play=True, kind="drama", heading=life_is_a_dream),
    dict(number=39960, author="browne", id="religio-medici", title="Religio Medici", year=1643, translator=None,
         heading=religio_medici, finish=browne_sections),
    dict(number=39962, author="browne", id="urn-burial", title="Urn Burial", year=1658, translator=None, heading=urn_burial,
         finish=without_next_title_page),
    dict(number=9105, author="la-rochefoucauld", id="maxims", title="Maxims", year=1665,
         translator="J. W. Willis Bund and J. Hain Friswell", heading=maxims, finish=one_maxim_each),
    dict(number=65636, author="cather", id="a-lost-lady", title="A Lost Lady", year=1923, translator=None, heading=lost_lady),
]

HUMAN = ["First and Last Things", "The History of the Moral Sentiments", "The Religious Life",
         "Concerning the Soul of Artists and Authors", "The Signs of Higher and Lower Culture", "Man in Society",
         "Wife and Child", "A Glance at the State", "Man Alone by Himself"]


def human(level, text, st):
    if text == "PREFACE":
        st["on"] = True
        return 0, H("Preface")
    if not st.get("on"):
        return "skip"
    if text.endswith("DIVISION."):
        st["d"] = st.get("d", 0) + 1
        return 0, H(HUMAN[st["d"] - 1], "Part", roman(st["d"]))
    if text.startswith("AN EPODE"):
        return 0, H("An Epode: Among Friends")
    m = numeral(text)
    return (1, H(ordinal=m.group(1) if m.group(1).isdigit() else str(roman_to_int(m.group(1))))) if m else None


next(b for b in PG_BOOKS if b["id"] == "human-all-too-human")["heading"] = human
