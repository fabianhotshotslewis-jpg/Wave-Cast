package com.fabianlewis.wavecast;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** King James Version (public domain), read from assets/kjv.txt. */
public class Bible {
    public static class Verse {
        public final int book, chapter, verse;
        public final String text;
        Verse(int b, int c, int v, String t) { book = b; chapter = c; verse = v; text = t; }
    }

    public final ArrayList<String> books = new ArrayList<>();
    /** books -> chapters -> verses */
    private final ArrayList<ArrayList<ArrayList<String>>> text = new ArrayList<>();
    public volatile boolean ready = false;

    public void load(Context ctx) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(ctx.getAssets().open("kjv.txt"), "UTF-8"))) {
            String line;
            ArrayList<ArrayList<String>> chapters = null;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("#")) {
                    books.add(line.substring(1));
                    chapters = new ArrayList<>();
                    text.add(chapters);
                    continue;
                }
                int a = line.indexOf('|'), b = line.indexOf('|', a + 1);
                if (a < 0 || b < 0 || chapters == null) continue;
                int ch = Integer.parseInt(line.substring(0, a));
                while (chapters.size() < ch) chapters.add(new ArrayList<>());
                chapters.get(ch - 1).add(line.substring(b + 1));
            }
            ready = true;
        } catch (Exception ignored) { }
    }

    public String ref(Verse v) { return books.get(v.book) + " " + v.chapter + ":" + v.verse; }

    public int chapters(int book) { return text.get(book).size(); }

    public Verse get(int book, int ch, int v) {
        if (book < 0 || book >= text.size()) return null;
        ArrayList<ArrayList<String>> cs = text.get(book);
        if (ch < 1 || ch > cs.size()) return null;
        ArrayList<String> vs = cs.get(ch - 1);
        if (v < 1 || v > vs.size()) return null;
        return new Verse(book, ch, v, vs.get(v - 1));
    }

    /** The verse after (+1) or before (-1), crossing chapters and books. */
    public Verse step(Verse v, int d) {
        Verse n = get(v.book, v.chapter, v.verse + d);
        if (n != null) return n;
        if (d > 0) {
            n = get(v.book, v.chapter + 1, 1);
            if (n == null && v.book + 1 < text.size()) n = get(v.book + 1, 1, 1);
        } else {
            if (v.chapter > 1) n = get(v.book, v.chapter - 1, text.get(v.book).get(v.chapter - 2).size());
            else if (v.book > 0) { int b = v.book - 1; int c = text.get(b).size(); n = get(b, c, text.get(b).get(c - 1).size()); }
        }
        return n;
    }

    private static final String[][] ALIAS = {
            {"gen", "Genesis"}, {"ex", "Exodus"}, {"exo", "Exodus"}, {"lev", "Leviticus"}, {"num", "Numbers"}, {"deut", "Deuteronomy"}, {"dt", "Deuteronomy"},
            {"josh", "Joshua"}, {"judg", "Judges"}, {"jdg", "Judges"}, {"ps", "Psalms"}, {"psa", "Psalms"}, {"psalm", "Psalms"}, {"pr", "Proverbs"}, {"prov", "Proverbs"},
            {"eccl", "Ecclesiastes"}, {"ecc", "Ecclesiastes"}, {"song", "Song of Solomon"}, {"sos", "Song of Solomon"}, {"songofsongs", "Song of Solomon"},
            {"isa", "Isaiah"}, {"jer", "Jeremiah"}, {"lam", "Lamentations"}, {"ezek", "Ezekiel"}, {"eze", "Ezekiel"}, {"dan", "Daniel"}, {"hos", "Hosea"},
            {"obad", "Obadiah"}, {"mic", "Micah"}, {"nah", "Nahum"}, {"hab", "Habakkuk"}, {"zeph", "Zephaniah"}, {"hag", "Haggai"}, {"zech", "Zechariah"}, {"mal", "Malachi"},
            {"mt", "Matthew"}, {"matt", "Matthew"}, {"mk", "Mark"}, {"mrk", "Mark"}, {"lk", "Luke"}, {"jn", "John"}, {"jhn", "John"}, {"rom", "Romans"},
            {"gal", "Galatians"}, {"eph", "Ephesians"}, {"phil", "Philippians"}, {"php", "Philippians"}, {"col", "Colossians"}, {"tit", "Titus"}, {"phlm", "Philemon"}, {"philem", "Philemon"},
            {"heb", "Hebrews"}, {"jas", "James"}, {"jude", "Jude"}, {"rev", "Revelation"}, {"revelations", "Revelation"},
            {"1sam", "1 Samuel"}, {"2sam", "2 Samuel"}, {"1kgs", "1 Kings"}, {"2kgs", "2 Kings"}, {"1ki", "1 Kings"}, {"2ki", "2 Kings"}, {"1chr", "1 Chronicles"}, {"2chr", "2 Chronicles"},
            {"1cor", "1 Corinthians"}, {"2cor", "2 Corinthians"}, {"1thess", "1 Thessalonians"}, {"2thess", "2 Thessalonians"}, {"1th", "1 Thessalonians"}, {"2th", "2 Thessalonians"},
            {"1tim", "1 Timothy"}, {"2tim", "2 Timothy"}, {"1pet", "1 Peter"}, {"2pet", "2 Peter"}, {"1pe", "1 Peter"}, {"2pe", "2 Peter"}, {"1jn", "1 John"}, {"2jn", "2 John"}, {"3jn", "3 John"},
    };

    private static String norm(String s) { return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "").replace("first", "1").replace("second", "2").replace("third", "3"); }

    public int findBook(String q) {
        String n = norm(q);
        if (n.isEmpty()) return -1;
        n = n.replaceFirst("^iii", "3").replaceFirst("^ii", "2").replaceFirst("^i(?=[a-z])", "1");
        for (String[] a : ALIAS) if (a[0].equals(n)) return books.indexOf(a[1]);
        for (int i = 0; i < books.size(); i++) if (norm(books.get(i)).equals(n)) return i;
        for (int i = 0; i < books.size(); i++) if (norm(books.get(i)).startsWith(n)) return i;
        return -1;
    }

    private static final Pattern REF = Pattern.compile("^\\s*((?:[1-3]|i{1,3})?\\s*[A-Za-z][A-Za-z .]*?)\\.?\\s*(\\d+)(?:\\s*[:.]\\s*(\\d+)(?:\\s*-\\s*(\\d+))?)?\\s*$");

    /** "John 3:16", "1 Cor 13:4-7", "Ps 23" (whole chapter), or words to search for. */
    public List<Verse> find(String q) {
        ArrayList<Verse> out = new ArrayList<>();
        if (!ready || q == null || q.trim().isEmpty()) return out;
        Matcher m = REF.matcher(q.trim());
        if (m.matches()) {
            int b = findBook(m.group(1));
            if (b >= 0) {
                int ch = Integer.parseInt(m.group(2));
                if (m.group(3) == null) {   // whole chapter
                    for (int v = 1; ; v++) { Verse x = get(b, ch, v); if (x == null) break; out.add(x); }
                } else {
                    int v1 = Integer.parseInt(m.group(3)), v2 = m.group(4) != null ? Integer.parseInt(m.group(4)) : v1;
                    int from = v1;
                    // a single verse also lists the rest of the chapter, so Next is easy
                    if (m.group(4) == null) v2 = Integer.MAX_VALUE;
                    for (int v = from; v <= v2; v++) { Verse x = get(b, ch, v); if (x == null) break; out.add(x); }
                }
                if (!out.isEmpty()) return out;
            }
        }
        String w = q.trim().toLowerCase(Locale.US);
        for (int b = 0; b < text.size() && out.size() < 150; b++) {
            ArrayList<ArrayList<String>> cs = text.get(b);
            for (int c = 0; c < cs.size() && out.size() < 150; c++) {
                ArrayList<String> vs = cs.get(c);
                for (int v = 0; v < vs.size() && out.size() < 150; v++)
                    if (vs.get(v).toLowerCase(Locale.US).contains(w)) out.add(new Verse(b, c + 1, v + 1, vs.get(v)));
            }
        }
        return out;
    }
}
