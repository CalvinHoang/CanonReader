<div align="center">

# Canon

**Plato, Shakespeare, Hume, Mill, William James and Nietzsche, a passage at a time.**

</div>

Canon is an Android app built from [Marginal Reader](https://github.com/CalvinHoang/MarginalReader). It keeps Marginal Reader's reading experience (native post typography, swipe between posts, explore, saved, dark mode), but the posts are passages from six authors' works rather than a website's feed.

## The front page

**Books** come first. Up to three can be on the go, each showing only the part you're up to ("Apology, part 3 of 8").

- A part waits until it is read, however long that takes. There is no schedule to fall behind.
- Finishing a part sends its book to the back and brings the next one to the top. You can also just keep reading.
- An unfinished part opens where you stopped. After a week away it opens a few lines earlier, or, at the start of a part, with the last lines of the one before.
- Start a book from its page in the library, from a passage, or from the short ones the front page suggests. Putting one down keeps its place.

Below them are four **passages** from a list of 30, each self-contained (most take one to three minutes), with a painting and a line from the text as its headline. One you finish is replaced the next day, and one you ignore for three days gives way to another.

`pipeline/picks.py` holds the list. It cuts each passage out of `canon.db`, stops if a boundary or headline isn't in the text word for word, and fetches the paintings from The Met's Open Access collection (public domain). To add picks, append to the list, because a pick's id is its position:

```bash
pip install pillow
python3 pipeline/picks.py
```

Lunar Home's left page shows the same books and passages through `CanonFeedProvider`.

## The library

Everything else is under **Explore**: every author, every work in reading order, and full-text search.

## What's in it

| Author | Works | Posts | Words |
|---|---|---|---|
| Plato | 28 dialogues (Jowett) | 506 | 693k |
| William Shakespeare | 39 plays, the Sonnets and 5 other poems | 1,131 | 970k |
| David Hume | *A Treatise of Human Nature*, *An Enquiry Concerning Human Understanding* | 222 | 263k |
| John Stuart Mill | *On Liberty*, *The Subjection of Women*, *Autobiography* | 131 | 168k |
| William James | *The Varieties of Religious Experience*, *Pragmatism*, *A Pluralistic Universe* | 221 | 274k |
| Friedrich Nietzsche | *Thus Spake Zarathustra* (Common), *Beyond Good and Evil* (Zimmern), *The Genealogy of Morals* (Samuel) | 405 | 206k |
| **Total** | | **2,498** | **2.57M** |

All texts are the [Standard Ebooks](https://standardebooks.org) editions, which are in the public domain.

**Not yet included.** Standard Ebooks hasn't produced these yet, so they aren't in the app: Hume's *Essays*, *Enquiry Concerning the Principles of Morals*, *Dialogues Concerning Natural Religion* and *History of England*; Mill's *Utilitarianism*, *Considerations on Representative Government*, *System of Logic* and *Principles of Political Economy*; James's *Principles of Psychology*, *The Will to Believe* and later essays; Nietzsche's *Birth of Tragedy*, *Untimely Meditations*, *Human, All Too Human*, *Daybreak*, *The Gay Science*, *Twilight of the Idols*, *The Antichrist* and *Ecce Homo*. Project Gutenberg has public-domain texts of most of these and is the natural next source.

## How the text becomes posts

The pipeline (`pipeline/`) never edits the authors' words. It only decides where to cut and adds packaging around the text.

- **Cuts come at the author's own boundaries**: a section, an aphorism, a scene, a sonnet, or a Zarathustra discourse. Chapters longer than about 2,000 words are split between whole paragraphs or speeches into parts of roughly 1,400 words (scenes are allowed up to about 2,600). Runs of very short aphorisms, such as *Beyond Good and Evil* Part IV, are grouped into one post.
- **Headlines** are the author's own section headings where they exist ("Of the Idea of Necessary Connection"). Otherwise they're the passage's own opening words ("He who fights with monsters should be careful lest he thereby become…"). Scenes are titled "Hamlet, Act III, Scene I", and sonnets "Sonnet 18: Shall I compare thee to a summer's day?".
- **A source line** under each headline says where the passage sits, e.g. "II: Of the Liberty of Thought and Discussion · Part 3 of 8".
- **Dialogue and drama** keep their speaker labels. The author's (and translators') notes appear at the foot of the post that references them.
- **Left out**: editors' introductions (for example W. L. Courtney's introduction to *On Liberty*), Jowett's long introductions and analyses to each dialogue, dedications, epigraph pages and cast lists.

`pipeline/verify.py` re-reads every source independently and checks, word for word and in order, that each work's posts laid end to end reproduce the author's text exactly. All 84 works pass.

### Rebuilding the corpus

```bash
cd pipeline
pip install -r requirements.txt
./fetch_sources.sh      # clones the Standard Ebooks repos into pipeline/se
python3 build.py        # writes out/canon.db and app/src/main/assets/canon.db.gz
python3 verify.py       # word-for-word check against the sources
```

After rebuilding, bump `versionCode` in `app/build.gradle.kts`. The app reinstalls its copy of the database whenever the version code changes.

## Building the app

Open the project in Android Studio and run the `app` configuration, or:

```bash
./gradlew :app:assembleDebug
```

The build matches Marginal Reader's toolchain (AGP 9, Kotlin 2.4, Compose, Hilt). It no longer needs networking, Room or Coil: the corpus is a bundled SQLite database (with FTS4 for search), and saved posts are stored as ids. The picks and their paintings are bundled assets.

## Disclaimer

Canon is an independent project. It is not affiliated with Standard Ebooks, Marginal Revolution or the translators' publishers.
