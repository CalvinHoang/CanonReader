#!/usr/bin/env python3
"""
Independent check that the posts reproduce the source text exactly.

For every work, the author's words are read straight from the Standard Ebooks XHTML
(a separate, simpler traversal than build.py uses) and compared, word for word and in
order, with the words of that work's posts laid end to end. Headings, the notes the
pipeline appends, and the few labels it inserts are excluded from both sides.
"""
import glob
import html
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import unicodedata
from concurrent.futures import ProcessPoolExecutor

from lxml import etree

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import build  # noqa: E402
import catalogue  # noqa: E402
import gutenberg  # noqa: E402

X, E = build.X, build.EPUB_TYPE
WORD = re.compile(r"[\w’'-]+", re.UNICODE)
HEADS = {"h1", "h2", "h3", "h4", "h5", "h6", "hgroup", "header"}


def words_of_source(el, repo, out):
    """Collect words under el, skipping headings, noterefs and excluded sections."""
    name = build.local(el)
    if not name:
        return
    t = build.types(el)
    if name in ("section", "article"):
        if el.get("id") in build.SKIP_IDS or el.get("id") in build.SKIP_REPO_IDS.get(repo, set()):
            return
        if t & build.SKIP_TYPES:
            return
    if name in HEADS:
        # only the section's own leading heading is packaging; later headings are content
        parent = el.getparent()
        first = next((c for c in parent if build.local(c)), None)
        if first is el or (first is not None and build.local(first) in HEADS and el is next(
                (c for c in parent if build.local(c) in HEADS), None)):
            if el.tail:
                out.extend(WORD.findall(el.tail))
            return
    if name == "a" and ("noteref" in t or "backlink" in t):
        if el.tail:
            out.extend(WORD.findall(el.tail))
        return
    if el.text:
        out.extend(WORD.findall(el.text))
    for c in el:
        words_of_source(c, repo, out)
        if not build.local(c) and c.tail:
            out.extend(WORD.findall(c.tail))
    if el.tail and el.getparent() is not None and name not in ("section", "article"):
        pass


def source_words(repo, root_filter=None, arguments=False):
    out = []
    for path in build.spine_files(repo):
        doc = etree.parse(path)
        body = doc.getroot().find(X + "body")
        for top in body:
            if build.local(top) not in ("section", "article"):
                continue
            if root_filter:
                for el in top.iter(X + "section", X + "article"):
                    if root_filter(el):
                        words_of_source_tail_safe(el, repo, out)
            else:
                words_of_source_tail_safe(top, repo, out, arguments)
    return out


def words_of_source_tail_safe(el, repo, out, arguments=False):
    # lxml keeps text after a child in child.tail; walk explicitly to keep order right
    def walk(e):
        name = build.local(e)
        if not name:
            return
        t = build.types(e)
        if name in ("section", "article"):
            if e.get("id") in build.SKIP_IDS or e.get("id") in build.SKIP_REPO_IDS.get(repo, set()):
                return
            if t & build.SKIP_TYPES:
                return
        skip_self = False
        if name in HEADS:
            parent = e.getparent()
            lead = None
            for c in parent:
                if build.local(c) in HEADS:
                    lead = c
                    break
                if build.local(c) in build.BLOCK_TAGS or build.local(c) in ("section", "article"):
                    break
            skip_self = lead is e
            if skip_self and arguments:
                for p in build.bridgeheads(e):
                    walk(p)
        if name == "a" and ("noteref" in t or "backlink" in t):
            skip_self = True
        if not skip_self:
            if e.text:
                out.extend(WORD.findall(e.text))
            for c in e:
                walk(c)
                if c.tail:
                    out.extend(WORD.findall(c.tail))
    walk(el)


def post_words(db, work_id):
    out = []
    for (h,) in db.execute("SELECT html FROM posts WHERE work_id=? ORDER BY work_seq", (work_id,)):
        h = h.split("<hr/><h4>Notes</h4>")[0]
        h = re.sub(r"<h4>.*?</h4>", " ", h)
        h = re.sub(r"^<p><i>Persons of the dialogue:</i>.*?</p>(<p><b>Scene:</b>.*?</p>)?", " ", h)
        h = re.sub(r"\[\d+\]", " ", h)                     # note markers
        h = re.sub(r"<p>\d+\.\u00a0", "<p>", h)            # numbers put on long numbered lists
        h = re.sub(r"<p>•\u00a0", "<p>", h)
        h = re.sub(r"<b>([^<]*?):</b>", r"<b>\1</b>", h)    # the colon after a speaker
        out.extend(WORD.findall(html.unescape(re.sub(r"<[^>]+>", " ", h))))
    return out


def compare(label, src, got):
    if src == got:
        print(f"OK    {label}: {len(got):,} words identical")
        return True
    if "".join(src) == "".join(got):
        # identical characters; only word breaks differ (superscripts such as H<sub>2</sub>O, 4<sup>me</sup>)
        print(f"OK    {label}: identical text ({len(got):,} words; superscripts joined)")
        return True
    n = next((i for i, (a, b) in enumerate(zip(src, got)) if a != b), min(len(src), len(got)))
    print(f"DIFF  {label}: source {len(src):,} words, posts {len(got):,} words; first difference at word {n}")
    print("      source:", " ".join(src[max(0, n - 12):n + 12]))
    print("      posts: ", " ".join(got[max(0, n - 12):n + 12]))
    return False


# ---------------------------------------------------------------------------
# Project Gutenberg books: checked against the plain-text edition, a separate file from the
# HTML that gutenberg.py reads. The plain text has the notes and headings mixed in, so every
# run of words it has and the posts lack must turn up in that work's notes or headings.
# ---------------------------------------------------------------------------

LOOSE = re.compile(r"[^\W_]+", re.UNICODE)


def loose(s):
    s = unicodedata.normalize("NFKD", s.replace("æ", "ae").replace("Æ", "Ae").replace("œ", "oe").replace("Œ", "Oe"))
    return LOOSE.findall("".join(c for c in s if not unicodedata.combining(c)).lower())


def plain_text(number):
    d = glob.glob(os.path.join(gutenberg.PG_DIR, f"*_{number}"))[0]
    for name, enc in ((f"{number}-0.txt", "utf-8"), (f"{number}-8.txt", "cp1252"), (f"{number}.txt", "cp1252")):
        path = os.path.join(d, name)
        if os.path.exists(path):
            s = open(path, encoding=enc, errors="replace").read()
            s = re.split(r"START OF (?:THE|THIS) PROJECT GUTENBERG", s, maxsplit=1)[-1]
            s = re.split(r"\*\*\* ?END OF", s)[0]
            # Gutenberg's own lists of quotations and contents between the volumes of Montaigne
            s = re.sub(r"ETEXT EDITOR.S BOOKMARKS:.*?(?=\n(?:BOOK THE|CHAPTER) |\Z)", " ", s, flags=re.S)
            s = re.sub(r"End of (?:the )?Project Gutenberg.*", " ", s, flags=re.S | re.I).replace("[Illustration]", " ")
            return re.sub(r"\[(?:Pg|pg|Page) ?[\w ]+\]|\{\w+\}", " ", s)
    raise FileNotFoundError(number)


def check_gutenberg(wid):
    book = next(b for b in catalogue.PG_BOOKS if b["id"] == wid)
    db = sqlite3.connect(os.path.join(build.OUT_DIR, "canon.db"))
    got, aside = [], []
    for h, title, section in db.execute("SELECT html, title, section FROM posts WHERE work_id=? ORDER BY work_seq", (wid,)):
        body, _, notes = h.partition("<hr/><h4>Notes</h4>")
        aside += loose(html.unescape(re.sub(r"<[^>]+>", " ", re.sub(r"\[\d+\]", " ", notes)))) + loose(section) + loose(title)
        body = re.sub(r"<h4>.*?</h4>", " ", body)
        got += loose(html.unescape(re.sub(r"</?[ib]>", "", re.sub(r"<(?:p|br/|/p|blockquote|/blockquote|hr/)>", " ", re.sub(r"\[\d+\]", " ", body)))))
    src = loose(plain_text(book["number"]))
    # start where the posts start; diff loses its way in long front matter
    text = " ".join(src)
    at, k = next((at, k) for k in range(60) if (at := text.rfind(" ".join(got[k:k + 9]))) > 0)
    src = src[max(0, text[:at].count(" ") - k - 3):]
    with tempfile.TemporaryDirectory() as t:
        for name, words in (("src", src), ("got", got)):
            with open(os.path.join(t, name), "w") as f:
                f.write("\n".join(words) + "\n")
        out = subprocess.run(["diff", "-d", os.path.join(t, "src"), os.path.join(t, "got")], capture_output=True, text=True).stdout
    known = set(zip(aside, aside[1:]))
    added, missing, run, extra, first = [], [], [], [], True

    def settle():
        nonlocal run, extra
        if "".join(run) != "".join(extra):
            if extra:
                added.append((" ".join(extra), " ".join(run)))
            elif len([w for w in run if w != "footnote" and not w.isdigit()]) > 2:
                hits = sum(p in known for p in zip(run, run[1:]))
                if hits < 0.5 * (len(run) - 1):
                    missing.append(" ".join(run))
        run, extra = [], []

    for line in out.split("\n"):
        if re.match(r"\d", line):
            settle()
        elif line.startswith("< "):
            run.append(line[2:])
        elif line.startswith("> "):
            extra.append(line[2:])
    settle()
    return wid, len(got), added, missing


def report_gutenberg(result):
    wid, n, added, missing = result
    allowed = EXPECTED.get(wid, (0, 0))
    ok = len(added) <= allowed[0] and len(missing) <= allowed[1]
    print(f"{'OK   ' if ok else 'DIFF '} {wid}: {n:,} words; {len(added)} runs differ from the plain text, "
          f"{len(missing)} runs in it are left out")
    if not ok or "-v" in sys.argv:
        for a, m in added[:40]:
            print(f"      posts: {a[:90]!r}  text: {m[:90]!r}")
        for m in missing[:40]:
            print(f"      left out ({len(m.split())} words): {m[:130]!r}")
    return ok


# Differences looked at by hand and accepted: (runs that differ, runs left out)
EXPECTED = {
    # slips in the plain text ("atheisim", "refusc", "raemoria"); a gloss the HTML hasn’t got, and an
    # editor’s remark that the two editions place differently
    "essays-montaigne": (3, 2),
    # the rest of the appendix (a doubtful essay) and Wisdom of the Ancients
    "essays-bacon": (0, 1),
    "essays-moral-and-political": (1, 0),     # "thiss"
    "political-discourses": (0, 1),           # three essays that are elsewhere in the library
    "faust": (1, 8),                          # a dropped "I"; captions and scene headings
    # headings, and notes that only give a reference
    "the-wisdom-of-life": (0, 5),
    "counsels-and-maxims": (0, 5),
    "religion-a-dialogue": (0, 1),
    "the-art-of-controversy": (0, 1),
    "on-human-nature": (0, 1),
    "the-birth-of-tragedy": (1, 2),           # a dropped "he"; the title, and an appendix of later notes
    "thoughts-out-of-season": (0, 1),         # the transcriber's note
    "human-all-too-human": (1, 0),            # "ithemselves"
    "human-all-too-human-ii": (1, 0),         # "mis deeds 117"
    "the-story-of-burnt-njal": (2, 0),        # "be" misread for "he"
    "life-is-a-dream": (0, 3),                # the headings of the acts
    # the note marks and marginal notes fall differently in the two editions; the rest are the headings, two
    # variant readings, and the other works in the same volumes
    "religio-medici": (0, 4),
    "urn-burial": (2, 4),
    # corrections to the edition ("secre{t}"), and the translators' comments between the maxims
    "maxims": (5, 114),
    "the-antichrist": (0, 1),                 # the byline
}


# works whose chapters open with the author's own summary
WITH_ARGUMENTS = {"don-quixote", "gullivers-travels", "castle-rackrent", "in-search-of-lost-time"}


def check_added_se(entry):
    repo, _, wid, *_ = entry
    db = sqlite3.connect(os.path.join(build.OUT_DIR, "canon.db"))
    return wid, source_words(repo, arguments=wid in WITH_ARGUMENTS), post_words(db, wid)


def main():
    if "--first" in sys.argv:
        return first_release()
    path = os.path.join(build.OUT_DIR, "canon.db")
    build.frozen(path)
    print(f"OK    posts 0 to {build.FROZEN_POSTS - 1} are exactly as first shipped")
    ok = True
    with ProcessPoolExecutor() as pool:
        for r in pool.map(check_added_se, catalogue.SE_BOOKS):
            ok &= compare(*r)
        for r in pool.map(check_gutenberg, [b["id"] for b in catalogue.PG_BOOKS]):
            ok &= report_gutenberg(r)
    print("ALL ACCOUNTED FOR" if ok else "SOME DIFFERENCES")
    return 0 if ok else 1


def first_release():
    """The frozen works against today's Standard Ebooks texts, which have had corrections since."""
    db = sqlite3.connect(os.path.join(build.OUT_DIR, "canon.db"))
    ok = True
    for repo, _, wid, _, _ in build.SINGLE_WORK_REPOS:
        ok &= compare(wid, source_words(repo), post_words(db, wid))
    # Plato: per dialogue, the '-text' section only
    repo = "plato_dialogues_benjamin-jowett"
    for did in build.PLATO_ORDER:
        src = []
        for path in build.spine_files(repo):
            doc = etree.parse(path)
            for el in doc.getroot().iter(X + "section"):
                if el.get("id") == f"{did}-text":
                    words_of_source_tail_safe(el, repo, src)
        ok &= compare(did, src, post_words(db, did))
    # Shakespeare
    for repo in sorted(os.listdir(build.SE_DIR)):
        if not repo.startswith("william-shakespeare") or repo.endswith("_poetry"):
            continue
        wid = repo.split("_")[-1]
        ok &= compare(wid, source_words(repo), post_words(db, wid))
    repo = "william-shakespeare_poetry"
    for path in build.spine_files(repo):
        doc = etree.parse(path)
        body = doc.getroot().find(X + "body")
        if "bodymatter" not in (body.get(E) or ""):
            continue
        for top in body:
            if build.local(top) in ("section", "article"):
                src = []
                words_of_source_tail_safe(top, repo, src)
                ok &= compare(top.get("id"), src, post_words(db, top.get("id")))
    print("ALL IDENTICAL" if ok else "SOME DIFFERENCES")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
