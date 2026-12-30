#!/usr/bin/env python3
"""
Reads Project Gutenberg books into the Units build.py cuts posts from.

Same rule as the rest of the pipeline: the words are never edited. What changes is
packaging only: page numbers go, straight quotes and double hyphens become typographic
ones, notes move to the foot of the post, and in Montaigne the 1877 editor's bracketed
insertions (sources and glosses in the middle of sentences) become notes too.

Sources are the public GitHub mirror of Project Gutenberg (see gutenberg.txt).
"""
import glob
import html
import os
import re
import subprocess
import sys
import tempfile

import lxml.html

HERE = os.path.dirname(os.path.abspath(__file__))
PG_DIR = os.path.join(HERE, "pg")
HEADS = {"h1", "h2", "h3", "h4", "h5", "h6"}
BLOCKS = {"p", "div", "blockquote", "pre", "table", "ul", "ol", "dl", "hr", "center", "section"} | HEADS
DROP = {"img", "style", "script", "head"}
PAGE_CLASSES = {"pagenum", "pageno", "tei-pb"}
ELIDED = r"(?:tis|twas|twere|twill|twould|twixt|gainst|neath|tween|em|mongst|scape|bout|mid|t)\b"


def squash(s):
    return " ".join(s.replace("\xad", "").replace("\u200b", "").replace("\xa0", " ").split())


def strip_tags(h):
    return squash(html.unescape(re.sub(r"<[^>]+>", "", re.sub(r"<br/>", " ", h))))


def smart(h):
    """Typographic quotes and dashes, looking through tags."""
    h = re.sub(r"(?<!-)-{2,3}(?!-)", "—", h)
    out, prev, i = [], " ", 0
    while i < len(h):
        c = h[i]
        if c == "<":
            j = h.index(">", i) + 1
            if h.startswith("<br", i):
                prev = " "
            out.append(h[i:j])
            i = j
            continue
        if c in "\"'":
            opening = prev in " \t\n([—–“‘-\u2003"
            if c == "'" and opening and re.match(ELIDED, h[i + 1:], re.I):
                opening = False
            c = {"\"": "“”", "'": "‘’"}[c][0 if opening else 1]
        out.append(c)
        prev = c
        i += 1
    # some editions already have curly quotes, with an opening one where the apostrophe belongs
    return re.sub("‘(?=" + ELIDED + ")", "’", "".join(out), flags=re.I)


class Reader:
    """Turns one book into events: ('h', level, text) and ('b', html, plain, [refs])."""

    def __init__(self, number):
        self.number = number
        found = glob.glob(os.path.join(PG_DIR, f"*_{number}"))
        assert found, f"Gutenberg #{number} missing: run fetch_sources.sh"
        self.dir = found[0]
        self.notes = {}       # key -> html
        self.numbers = {}     # key -> the number shown
        self.events = []

    # build.py asks for a note's text through this, as it does for Standard Ebooks
    def note_html(self, ref):
        return self.notes.get(ref, "")

    def ref(self, key):
        n = self.numbers.setdefault(key, len(self.numbers) + 1)
        self.pending.append((str(n), key))
        return f"[{n}]"

    def add_block(self, h, wrap="p"):
        h = re.sub(r"\s*<br/>\s*", "<br/>", h.strip())
        h = re.sub(r"^(?:<br/>)+|(?:<br/>)+$", "", h).strip()
        plain = re.sub(r"\[\d+\]", "", strip_tags(h))
        if not re.search(r"\w", plain) and not self.pending:
            return                                             # rows of asterisks and the like
        if wrap == "blockquote":
            h = f"<blockquote><p>{h}</p></blockquote>"
        else:
            h = f"<p>{h}</p>"
        self.events.append(("b", smart(h), strip_tags(re.sub(r"\[\d+\]", "", smart(h))), self.pending))
        self.pending = []


# where the plain text's accented letter is itself a scanning error for a plain one
MISREAD = {"irréligion": "irreligion", "atheisïm": "atheism", "caméléon": "cameleon", "refusç": "refuse",
           "ÿet": "yet", "régula": "regula", "ingénia": "ingenia", "numéro": "numero", "aliéna": "aliena",
           "procédat": "procedat", "ræmoria": "memoria"}


def restore_letters(markup, plain):
    """#3600's HTML has lost every accented letter and ligature (“gelid” for “gelidæ”), but its
    plain text has them. Line the two up and put back a word only where dropping the plain
    text's accented letters gives exactly what the HTML has."""
    spans = [m for m in re.finditer(r"<[^>]*>|&\w+;|[^\W_]+", markup) if m.group()[0] not in "<&"]
    words = re.findall(r"[^\W_]+", plain)
    bare = [re.sub(r"[^\x00-\x7f]", "", w) for w in words]
    keep = [i for i, b in enumerate(bare) if b]
    with tempfile.TemporaryDirectory() as t:
        for name, ws in (("a", [m.group() for m in spans]), ("b", [bare[i] for i in keep])):
            with open(os.path.join(t, name), "w") as f:
                f.write("\n".join(ws) + "\n")
        out = subprocess.run(["diff", os.path.join(t, "a"), os.path.join(t, "b")], capture_output=True, text=True).stdout
    # walk the matching stretches between the differences
    pairs, a, b = [], 0, 0
    for m in re.finditer(r"^(\d+)(?:,(\d+))?([acd])(\d+)(?:,(\d+))?$", out, re.M):
        a0, a1, op, b0, b1 = m.groups()
        a_from, b_from = int(a0) - (op != "a"), int(b0) - (op != "d")
        pairs += zip(range(a, a_from), range(b, b_from))
        a, b = int(a1 or a0), int(b1 or b0)
    pairs += zip(range(a, len(spans)), range(b, len(keep)))
    fixes = [(spans[i], MISREAD.get(words[keep[j]], words[keep[j]])) for i, j in pairs if words[keep[j]] != bare[keep[j]]]
    for m, w in reversed(fixes):
        markup = markup[:m.start()] + w + markup[m.end():]
    return markup


class HtmlReader(Reader):
    def __init__(self, number, inline_notes=False, slips=(), restore=False):
        super().__init__(number)
        path = glob.glob(os.path.join(self.dir, f"{number}-h", "*.htm*"))[0]
        raw = open(path, "rb").read()
        m = re.search(rb"charset=[\"']?([\w-]+)", raw[:3000])
        enc = m.group(1).decode() if m else "utf-8"
        enc = {"iso-8859-1": "cp1252"}.get(enc.lower(), enc)
        text = re.sub(r"^\s*<\?xml[^>]*\?>", "", raw.decode(enc))
        text = re.sub(r"\{p[\dxvi]+\}", "", text)                 # page marks in #59792
        for wrong, right in slips:                               # typing slips the plain text doesn't have
            assert text.count(wrong) == 1, (number, wrong)
            text = text.replace(wrong, right)
        if restore:
            text = restore_letters(text, open(os.path.join(self.dir, f"{number}-0.txt"), encoding="utf-8").read())
        self.inline_notes = inline_notes
        self.pending = []
        self.buf = []
        body = lxml.html.document_fromstring(text).find("body")
        for tag in body.xpath(".//comment()"):
            tag.drop_tree()
        self.collect_notes(body)
        self.walk(body)
        self.flush()

    # --- notes --------------------------------------------------------------
    def collect_notes(self, body):
        def keep(keys, el):
            for a in el.xpath(".//a[starts-with(@href,'#')]"):
                if re.fullmatch(r"\W*\w{1,4}\W*", a.text_content() or "") and a in list(el.iter())[:6]:
                    a.drop_tree()
                    break
            for s in el.xpath(".//span[contains(@class,'label')]"):
                s.drop_tree()
            paras = el.xpath(".//p") or [el]
            text = " ".join(self.inline(p) for p in paras)
            text = smart(re.sub(r"\s*<br/>\s*", "<br/>", squash(text)))
            text = re.sub(r"^(?:<br/>|\s)+|(?:<br/>|\s)+$", "", text)
            text = re.sub(r"^[.\s]+", "", text)
            for k in keys:
                self.notes[k] = text

        done = []
        for el in body.xpath("//*[contains(concat(' ',@class,' '),' footnote ')]"):
            keys = [x for x in [el.get("id")] + [a.get("id") or a.get("name") for a in el.xpath(".//a")] if x]
            keep(keys, el)
            done.append(el)
        for dt in body.xpath("//dt[contains(@class,'notelabel')]"):       # TEI editions
            dd = dt.getnext()
            keep([a.get("id") for a in dt.xpath(".//a") if a.get("id")], dd)
            done += [dt, dd]
        for a in body.xpath("//a[starts-with(@name,'Footnote_') or starts-with(@id,'fn')]"):
            key = a.get("name") or a.get("id")
            if key in self.notes or not re.fullmatch(r"Footnote_\w+|fn\d+", key):
                continue
            if key.startswith("fn"):                                      # #59792: the anchor opens the note
                el = a.getparent()
                a.drop_tree()
                keep([key], el)
                done.append(el)
            else:                                                         # #11224: the note follows its anchor
                el = next(x for x in a.itersiblings() if x.tag == "div") if any(
                    x.tag == "div" for x in a.itersiblings()) else a.getparent().getnext()
                keep([key], el)
                label = a.getnext()
                if label is not None and label.tag == "a":
                    label.drop_tree()
                done.append(el)
        for el in done:
            if el.getparent() is not None:
                el.drop_tree()

    # --- text ---------------------------------------------------------------
    @staticmethod
    def text(s):
        s = (s or "").replace("\xad", "").replace("\u200b", "").replace("\xa0", " ")
        return html.escape(re.sub(r"\s+", " ", s), quote=False)

    def element(self, c):
        """One inline element, without its tail."""
        cls = set((c.get("class") or "").split())
        if c.tag in DROP or cls & PAGE_CLASSES:
            return ""
        if any(k.startswith("sidenote") for k in cls):         # Browne's own notes in the margin
            key = f"side{len(self.notes)}"
            self.notes[key] = smart(squash(self.inline(c)))
            return self.ref(key) + " "
        if c.tag == "br":
            return "<br/>"
        if c.tag == "a":
            target = (c.get("href") or "")[1:]
            if (c.get("href") or "").startswith("#") and target in self.notes:
                return self.ref(target)
        inner = self.inline(c)
        if not inner.strip():
            return inner
        style = (c.get("style") or "").replace(" ", "")
        if c.tag in ("i", "em", "cite") or "font-style:italic" in style:
            return inner if inner.startswith("<i>") and inner.endswith("</i>") else f"<i>{inner}</i>"
        if c.tag in ("b", "strong"):
            return f"<b>{inner}</b>"
        return inner

    def inline(self, el):
        out = [self.text(el.text)]
        for c in el:
            if isinstance(c.tag, str):
                out.append(self.element(c))
            out.append(self.text(c.tail))
        return "".join(out)

    def lift(self, h):
        """Montaigne: —[Seneca, Ep., 77.]— in mid-sentence becomes a note."""
        if not self.inline_notes:
            return h

        def sub(m):
            key = f"ed{len(self.notes)}"
            self.notes[key] = smart(m.group(1).strip())
            tail = " " if re.match(r"\w", h[m.end():m.end() + 1] or "") else ""
            return self.ref(key) + tail
        return re.sub(r"\s*(?:—\s*)?\[((?:[^\[\]]|\[[^\[\]]*\])*)\](?:\s*—)?", sub, h)

    # --- blocks ---------------------------------------------------------------
    def flush(self, wrap="p"):
        h = "".join(self.buf)
        self.buf = []
        for part in re.split(r"(?:\s*<br/>\s*){2,}", h):
            if part.strip():
                self.add_block(self.lift(part), wrap)

    def verse(self, el):
        """Poems marked up line by line: one paragraph per stanza."""
        groups = el.xpath(".//*[contains(concat(' ',@class,' '),' group ') or contains(concat(' ',@class,' '),' stanza ')]") or [el]
        for g in groups:
            lines = []
            for ln in g.xpath(".//*[contains(concat(' ',@class,' '),' line ')]"):
                m = re.search(r"\bin(?:dent)?(\d+)", ln.get("class"))
                lines.append("\u2003" * (int(m.group(1)) // 2 if m else 0) + self.inline(ln).strip())
            self.buf = ["<br/>".join(lines)]
            self.flush()

    def walk(self, el):
        self.buf.append(self.text(el.text))
        for c in el:
            if isinstance(c.tag, str):
                self.child(c)
            self.buf.append(self.text(c.tail))

    def child(self, c):
        cls = set((c.get("class") or "").split())
        if c.tag in DROP or cls & PAGE_CLASSES:
            return
        if c.tag not in BLOCKS and not any(d.tag in BLOCKS for d in c.iterdescendants() if isinstance(d.tag, str)):
            self.buf.append(self.element(c))
            return
        self.flush()
        if c.tag in HEADS or "parnum" in cls:
            level = int(c.tag[1]) if c.tag in HEADS else 9
            before = len(self.pending)
            text = strip_tags(self.inline(c))
            self.events.append(("h", level, smart(re.sub(r"\[\d+\]", "", text)).strip(), self.pending[before:]))
            self.pending = []
        elif c.tag == "hr":
            pass
        elif cls & {"linegroup", "poetry"}:
            self.verse(c)
        elif c.tag == "pre":
            rows = [re.sub(r"\s+$", "", r) for r in (c.text_content() or "").split("\n")]
            para = []
            for r in rows + [""]:
                if r.strip():
                    para.append(self.text(r.strip()))
                elif para:
                    # a quotation, or the 1877 editor's translation of it, printed just below in
                    # brackets; the translation stays where it is, since the reader wants it there
                    gloss = para[0].startswith("[")
                    self.add_block((" " if gloss else "<br/>").join(para), "blockquote")
                    para = []
        elif c.tag == "table":
            for tr in c.iter("tr"):
                self.buf = [" — ".join(x for x in (self.inline(td).strip() for td in tr) if x)]
                self.flush()
        elif c.tag == "blockquote" or "blockquot" in cls:
            start = len(self.events)
            self.walk(c)
            self.flush()
            self.events[start:] = [
                (e[0], f"<blockquote>{e[1]}</blockquote>", *e[2:]) if e[0] == "b" and not e[1].startswith("<bl") else e
                for e in self.events[start:]]
        else:
            self.walk(c)
            self.flush()


class TextReader(Reader):
    """Plain-text books (Schopenhauer): blank-line paragraphs, _italics_, [Footnote 1: …]."""

    def __init__(self, number):
        super().__init__(number)
        raw = open(os.path.join(self.dir, f"{number}-8.txt"), encoding="cp1252").read().replace("\r", "")
        raw = re.split(r"\*\*\* ?START OF[^*]*\*\*\*", raw)[1]
        raw = re.split(r"\*\*\* ?END OF", raw)[0]
        self.pending = []
        # lift the notes out, matching brackets, and leave a mark where an unnumbered one stood
        found, out, i = [], [], 0
        while True:
            j = raw.find("[Footnote", i)
            if j < 0:
                out.append(raw[i:])
                break
            depth, k = 0, j
            while True:
                depth += {"[": 1, "]": -1}.get(raw[k], 0)
                k += 1
                if depth == 0:
                    break
            m = re.match(r"\[Footnote ?(\d*)\s*:\s*(.*)\]$", raw[j:k], re.S)
            assert m, raw[j:j + 80]
            out.append(raw[i:j])
            if m.group(1):
                found.append((m.group(1), m.group(2)))
            else:
                key = f"u{len(self.notes)}"
                self.notes[key] = self.style(m.group(2))
                out.append(f"\x01{key}\x02")
            i = k
        text = "".join(out)
        marks = [m for m in re.finditer(r"\[(\d+)\]", text)]
        waiting = list(found)
        built, last, latest = [], 0, {}
        for m in marks:
            k = next((n for n, f in enumerate(waiting[:6]) if f[0] == m.group(1)), None)
            if k is None:                       # a second mark for the note just given
                key = latest[m.group(1)]
            else:
                key = latest[m.group(1)] = f"n{len(self.notes)}"
                self.notes[key] = self.style(waiting.pop(k)[1])
            built += [text[last:m.start()], f"\x01{key}\x02"]
            last = m.end()
        text = "".join(built) + text[last:]
        if waiting:
            print(f"warning: #{number} {len(waiting)} notes without a mark", file=sys.stderr)
        for para in re.split(r"\n\s*\n", text):
            if not para.strip():
                continue
            self.paragraph(para.strip("\n"))

    @staticmethod
    def style(s):
        s = html.escape(s.strip(), quote=False)
        s = re.sub(r"\[Greek: ?([^\]]*)\]", r"_\1_", s)
        s = re.sub(r"\n\s*\n", "<br/>", s)
        s = re.sub(r"_([^_]+)_", r"<i>\1</i>", s)
        return smart(re.sub(r"\s+", " ", s))

    def paragraph(self, para):
        rows = para.split("\n")
        indented = all(r.startswith("  ") for r in rows if r.strip())
        s = "\x03".join(r.strip() for r in rows) if indented else para
        s = html.escape(s, quote=False)
        s = re.sub(r"\[Greek: ?([^\]]*)\]", r"_\1_", s)
        s = re.sub(r"_([^_]+)_", r"<i>\1</i>", s)
        s = re.sub(r"\s+", " ", s).replace("\x03", "<br/>")
        s = re.sub(r"\x01(\w+)\x02", lambda m: self.ref(m.group(1)), s)
        plain = strip_tags(s)
        bare = re.sub(r"\[\d+\]", "", plain).strip()
        if not bare and self.events and self.events[-1][0] == "b":
            # a note printed as a paragraph of its own belongs to the one before
            kind, block, before, refs = self.events[-1]
            close = block.rindex("</")
            self.events[-1] = (kind, block[:close] + s + block[close:], before + plain, refs + self.pending)
            self.pending = []
            return
        # Text books have no heading markup; candidates are short paragraphs with no lower case.
        if not indented and re.search(r"[A-Z]", bare) and bare == bare.upper() and len(bare) < 90:
            self.events.append(("h", 1, smart(bare), self.pending))
            self.pending = []
            return
        m = re.match(r"SECTION (\d+)\. ", s)
        if m:
            self.events.append(("h", 9, f"SECTION {m.group(1)}.", []))
            s = s[m.end():]
        self.add_block(s, "blockquote" if indented else "p")


class PlayReader(Reader):
    """A plain-text play: acts, scenes, NAME.  speech, [directions] and [footnote] paragraphs."""

    SPEAKER = re.compile(r"([A-Z]{2,}(?: [A-Z]{2,})*|A S[A-Z]+)(?: ?[\[(]([^\])]*)[\])])?(?:[.:]\s+|\s{2,}|(?<=\])\s)(?=\S)")

    def __init__(self, number):
        super().__init__(number)
        raw = open(os.path.join(self.dir, f"{number}.txt"), encoding="cp1252").read().replace("\r", "")
        raw = re.split(r"End of (?:the )?Project Gutenberg", raw[raw.index("ACT THE FIRST."):])[0]
        self.pending = []
        setting, before, in_scene = [], True, False
        for para in re.split(r"\n\s*\n", raw):
            para = para.strip()
            if not re.search(r"\w", para):
                continue
            head = re.fullmatch(r"(?:ACT THE|SCENE) \w+\.", para)
            if head:
                self.events.append(("h", 1 if para.startswith("ACT") else 2, para, []))
                before, in_scene = True, para.startswith("SCENE")
                if in_scene:
                    self.events += setting
                    setting = []
                continue
            note = re.match(r"\**\[footnote\] *\**", para)
            if note:
                self.note(self.line(para[note.end():].replace("\n", " ")))
                continue
            said = self.SPEAKER.match(para)
            if said:
                before = False
                name = " ".join(w.capitalize() for w in said.group(1).split())
                direction = f" <i>{self.line(said.group(2).strip(' .'))}</i>" if said.group(2) else ""
                rows = para[said.end():].split("\n")
                h = f"<b>{name}</b>{direction}<br/>" + "<br/>".join(self.line(r) for r in rows)
            elif before or re.fullmatch(r"\[[^\]]*\]?", para):
                if para == para.upper():
                    para = title_case(para) + "."
                h = f"<i>{re.sub('</?i>', '', self.line(para.strip('[]').replace(chr(10), ' ')))}</i>"
            else:
                h = "<br/>".join(self.line(r) for r in para.split("\n"))
            n = len(self.events)
            self.add_block(h)
            if not in_scene:
                setting += self.events[n:]
                del self.events[n:]

    @staticmethod
    def line(s):
        s = re.sub(r"\[([^\]]*)(?:\]|$)", r"<i>[\1]</i>", html.escape(re.sub(r"\s+", " ", s.strip()), quote=False))
        return s.replace(" -- ", "—").replace(" --", "—").replace("-- ", "—")

    def note(self, text):
        """The note belongs to the last starred word not yet given one."""
        i = max(i for i, e in enumerate(self.events) if e[0] == "b" and "*" in e[1])
        kind, h, plain, refs = self.events[i]
        key = f"n{len(self.notes)}"
        self.notes[key] = smart(text)
        self.pending = []
        mark = self.ref(key)
        self.events[i] = (kind, re.sub(r"\*+", mark, h, count=1), plain.replace("*", ""), refs + self.pending)
        self.pending = []


# ---------------------------------------------------------------------------
# From events to Units
# ---------------------------------------------------------------------------

SMALL = {"a", "an", "the", "and", "or", "of", "to", "in", "on", "for", "at", "by", "from", "with", "that", "as", "is", "be", "but", "our", "are"}


def title_case(s):
    """Headings printed in capitals, set the way the rest of the library sets them."""
    s = s.strip(" .")
    if s != s.upper():
        return s
    words = s.lower().split()
    out = []
    for i, w in enumerate(words):
        start = i == 0 or words[i - 1].endswith((":", "—", ".", "?"))
        if w in SMALL and not start and i < len(words) - 1:
            out.append(w)
        else:
            out.append(re.sub(r"(^|[-—“‘(])([a-zà-ÿ])", lambda m: m.group(1) + m.group(2).upper(), w))
    return " ".join(out)


def units(reader, book, Unit, count_words):
    """book['heading'](level, text, state) says what each heading is:

      'skip'            leave out everything until the next real heading (contents, introductions)
      None              packaging within a section: ignore the heading itself
      'text'            keep it in the text as a small heading
      (depth, Heading)  start a section at that depth
    """
    out, path, unit, on, n = [], [], None, False, 0
    state, held = {}, []
    for ev in reader.events:
        if re.match(r"\W*End of (?:the |this )?Project Gutenberg", ev[2], re.I):
            break                                              # the licence follows
        if ev[0] == "h":
            what = book["heading"](ev[1], ev[2], state)
            if what == "skip":
                on, unit = False, None
                continue
            if what is None:
                continue
            if what != "text":
                depth, heading = what
                n += 1
                path = path[:depth] + [(f"n{n}", heading)]
                on = True
                unit = Unit(path=list(path), kind=book.get("kind", "prose"))
                held = list(ev[3])                             # a note on the heading itself
                out.append(unit)
                continue
            if on:
                unit.blocks.append(f"<h4>{html.escape(ev[2], quote=False)}</h4>")
                unit.plain.append("")
                unit.words.append(0)
                unit.notes.extend(ev[3])
            continue
        if not on or ev[2] == "Footnotes":
            continue
        _, h, plain, refs = ev
        if held:
            marks = "".join(f"[{num}]" for num, _ in held)
            h = re.sub(r"^((?:<\w+>)*)", lambda m: f"{m.group(1)}{marks} ", h, count=1)
            refs, held = held + refs, []
        unit.blocks.append(h)
        unit.plain.append(plain)
        unit.words.append(count_words(plain))
        unit.notes.extend(refs)
    out = [u for u in out if u.blocks]
    if "finish" in book:
        out = book["finish"](out)
    return out
