<div align="center">

# Canon

**Homer to Joyce, a passage at a time.**

</div>

Canon is an Android app built from [Marginal Reader](https://github.com/CalvinHoang/MarginalReader). It keeps Marginal Reader's reading experience (native post typography, swipe between posts, explore, saved, dark mode), but the posts are passages from thirty authors' works rather than a website's feed.

## The front page

**Books** come first. Up to three can be on the go, each showing only the part you're up to ("Apology, part 3 of 8").

- A part waits until it is read, however long that takes. There is no schedule to fall behind.
- Finishing a part sends its book to the back and brings the next one to the top. You can also just keep reading.
- An unfinished part opens where you stopped. After a week away it opens a few lines earlier, or, at the start of a part, with the last lines of the one before.
- Start a book from its page in the library, from a passage, or from the short ones the front page suggests. Putting one down keeps its place.

**Today** is a set of four books drawn at random from the whole library, each by a different author, and each at the first part you haven't read: one might be fifty parts in and the next at its beginning.

- The books are a lottery, and authors are drawn before works, so Nietzsche's ten books come up no more often than Montaigne's one.
- Finish the set and another four come at once, as often as you like. The shuffle button swaps it for another at any time, and a new day starts a new one.
- Settings limits the lottery to 4, 8 or 12 books, to get further into each. When one is finished another takes its place, and any can be swapped.
- A book appears with a painting if one of the hand-picked passages comes from it.

**Continue**, at the bottom, holds anything you left partway through, until you finish it or remove it. Removing it keeps your place. A book waiting there isn't drawn for Today while there are others, so a chapter that takes weeks doesn't use up one of the four.

The reading screen shows how far in you are and the time left.

Lunar Home's left page shows the same page through `CanonFeedProvider`.

## The library

Everything else is under **Explore**: every author, every work in reading order, and full-text search. Each author and work shows how much of it you've read, counted in words so that part of a long chapter shows, and each part whether it's finished or how far in you are.

**A famous passage** opens one of 48 short passages picked by hand, unread ones first, each self-contained (most take one to three minutes), with a painting and a line from the text as its headline.

`pipeline/picks.py` holds the list. It cuts each passage out of `canon.db`, stops if a boundary or headline isn't in the text word for word, and fetches the paintings from The Met's and the Art Institute of Chicago's open-access collections (public domain). To add picks, append to the list, because a pick's id is its position:

```bash
pip install pillow
python3 pipeline/picks.py
```

## What's in it

| Author | Works | Posts | Words |
|---|---|---|---|
| Homer | The *Iliad* and the *Odyssey* (Bryant) | 192 | 267k |
| Sophocles | All 7 surviving plays (Storr) | 53 | 81k |
| Plato | 28 dialogues (Jowett) | 466 | 693k |
| Virgil | The *Aeneid* (Dryden) | 75 | 106k |
| Dante Alighieri | *The Divine Comedy* (Longfellow) | 100 | 113k |
| The Icelandic sagas | *The Story of Burnt Njal* (Dasent) | 158 | 125k |
| Michel de Montaigne | *Essays*, complete (Cotton) | 348 | 479k |
| Miguel de Cervantes | *Don Quixote* (Ormsby) | 128 | 406k |
| Francis Bacon | *Essays* | 63 | 52k |
| Christopher Marlowe | *Doctor Faustus* | 17 | 12k |
| William Shakespeare | 39 plays, the Sonnets and 5 other poems | 1,096 | 971k |
| Pedro Calderón de la Barca | *Life Is a Dream* (MacCarthy) | 40 | 21k |
| Sir Thomas Browne | *Religio Medici*, *Urn Burial* | 82 | 47k |
| John Milton | *Paradise Lost* | 59 | 82k |
| François de La Rochefoucauld | *Maxims* (Bund and Friswell) | 55 | 21k |
| Jonathan Swift | *Gulliver's Travels* | 41 | 104k |
| David Hume | *A Treatise of Human Nature*, both *Enquiries*, *Dialogues Concerning Natural Religion*, 13 of the *Essays, Moral and Political*, *Political Discourses* | 336 | 447k |
| Johann Wolfgang von Goethe | *Faust*, Part One (Taylor) | 32 | 33k |
| Maria Edgeworth | *Castle Rackrent* | 3 | 27k |
| Arthur Schopenhauer | 7 volumes of essays from *Parerga and Paralipomena* (Saunders) | 226 | 230k |
| Ralph Waldo Emerson | *Essays*, both series | 94 | 131k |
| John Stuart Mill | *On Liberty*, *Utilitarianism*, *The Subjection of Women*, *Autobiography* | 141 | 191k |
| Charles Dickens | *Bleak House* | 68 | 355k |
| Herman Melville | *Moby-Dick* | 139 | 211k |
| Leo Tolstoy | *War and Peace* (Maude), *Anna Karenina* (Garnett) | 603 | 913k |
| William James | *The Varieties of Religious Experience*, *Pragmatism*, *A Pluralistic Universe* | 204 | 274k |
| Friedrich Nietzsche | *The Birth of Tragedy* (Haussmann), *Thoughts Out of Season*, Part II (Collins), *Human, All Too Human* (Zimmern; Part II, Cohn), *The Dawn of Day* (Kennedy), *The Gay Science* and *Thus Spake Zarathustra* (Common), *Beyond Good and Evil* (Zimmern), *The Genealogy of Morals* (Samuel), *The Antichrist* (Mencken) | 2,124 | 688k |
| Marcel Proust | *In Search of Lost Time*, the first six of seven volumes (Scott Moncrieff) | 26 | 1.22M |
| Willa Cather | *A Lost Lady* | 18 | 34k |
| James Joyce | *Ulysses* | 18 | 264k |
| **Total** | **135 works** | **7,005** | **8.60M** |

Most texts are the [Standard Ebooks](https://standardebooks.org) editions. Those Standard Ebooks hasn't produced come from [Project Gutenberg](https://www.gutenberg.org): Montaigne, Bacon, Goethe, Schopenhauer, *Utilitarianism*, Hume's *Dialogues* and essays, *Njal*, Calderón, Browne, La Rochefoucauld, Cather, and every Nietzsche except *Zarathustra*, *Beyond Good and Evil* and *The Genealogy of Morals*. All are in the public domain in the United States. Elsewhere it can depend on when the translator died.

**Not included.** The last volume of Proust, whose English translation dates from 1931. Hume's *History of England* and his remaining essays; Mill's *Considerations on Representative Government*, *System of Logic* and *Principles of Political Economy*; James's *Principles of Psychology*, *The Will to Believe* and later essays; *Faust*, Part Two; Schopenhauer's *The World as Will and Representation*; Milton's other poems; Marlowe's other plays. Nietzsche's *Twilight of the Idols*, *Ecce Homo* and the first part of *Thoughts Out of Season* are left out because their translator, Anthony Ludovici, died in 1971.

## How the text becomes posts

The pipeline (`pipeline/`) never edits the authors' words. It only decides where to cut and adds packaging around the text. The exceptions are scanning errors in the Project Gutenberg files, each corrected explicitly in `catalogue.py` or `gutenberg.py`.

- **Cuts come at the author's own boundaries**: a section, an aphorism, a scene, a sonnet, or a Zarathustra discourse. **Works added from version 0.8 on are never cut inside a chapter**, however long it runs (the longest, in *The Guermantes Way*, is 134,000 words). In the earlier ones, chapters longer than about 2,000 words are split between whole paragraphs or speeches into parts of roughly 1,400 words (scenes are allowed up to about 2,600). Runs of very short aphorisms, such as *Beyond Good and Evil* Part IV, are grouped into one post.
- **Headlines** are the author's own section headings where they exist ("Of the Idea of Necessary Connection"). Otherwise they're the passage's own opening words ("He who fights with monsters should be careful lest he thereby become…"). Scenes are titled "Hamlet, Act III, Scene I", and sonnets "Sonnet 18: Shall I compare thee to a summer's day?". The episodes of *Ulysses*, printed without titles, have the names Joyce used for them. A summary the author printed under a chapter number ("Which treats of the character and pursuits of…") opens the chapter and gives it its headline.
- **A source line** under each headline says where the passage sits, e.g. "II: Of the Liberty of Thought and Discussion · Part 3 of 8".
- **Dialogue and drama** keep their speaker labels. The author's (and translators') notes appear at the foot of the post that references them.
- **Left out**: editors' introductions (for example W. L. Courtney's introduction to *On Liberty*), Jowett's long introductions and analyses to each dialogue, dedications, epigraph pages and cast lists, and in La Rochefoucauld the translators' comments printed between the maxims.

`pipeline/verify.py` re-reads the sources independently. For Standard Ebooks works it checks, word for word and in order, that the posts laid end to end reproduce the author's text exactly. For Project Gutenberg works it compares the posts, built from the HTML edition, with the separate plain-text edition; the few differences have been looked at by hand and are listed in the script. *Life Is a Dream* exists only as plain text, so there the check only shows that nothing was dropped.

The 5,626 posts shipped before version 0.8 are **frozen**: `build.py` copies them from the shipped database instead of rebuilding them, because saved posts are stored by position and Standard Ebooks has corrected some texts since. New works (`catalogue.py`) go after them, so nothing a reader saved moves. Once version 0.8 has shipped, the next works should go after post 7,004 in the same way: raise `FROZEN_POSTS` and `FROZEN_SHA256` in `build.py`.

### Rebuilding the corpus

```bash
cd pipeline
pip install -r requirements.txt
./fetch_sources.sh      # clones the sources into pipeline/se and pipeline/pg
python3 build.py        # writes out/canon.db and app/src/main/assets/canon.db.gz
python3 verify.py       # checks the posts against the sources
```

After rebuilding, bump `versionCode` in `app/build.gradle.kts`. The app reinstalls its copy of the database whenever the version code changes. The search index isn't shipped: the phone builds it from the texts, and again when they change.

## Building the app

Open the project in Android Studio and run the `app` configuration, or:

```bash
./gradlew :app:assembleDebug
```

The build matches Marginal Reader's toolchain (AGP 9, Kotlin 2.4, Compose, Hilt). It no longer needs networking, Room or Coil: the corpus is a bundled SQLite database (with FTS4 for search), and saved posts are stored as ids. The picks and their paintings are bundled assets.

## Disclaimer

Canon is an independent project. It is not affiliated with Standard Ebooks, Project Gutenberg, Marginal Revolution or the translators' publishers.
