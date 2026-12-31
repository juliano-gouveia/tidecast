package app.tidecast.tv;

/** Providers decorate their names with ticks, blocks and lines. This takes the decoration off for reading; saved names stay as they are. */
final class Names {
    private static boolean plain(int c) { return Character.isLetterOrDigit(c) || c == '(' || c == ')' || c == '[' || c == ']' || c == '+' || c == '!' || c == '?' || c == '.' || c == '\'' || c == '"' || c == '&' || c == '$' || c == '€' || c == '£' || Character.getType(c) == Character.NON_SPACING_MARK; }
    /** Emoji such as flags stay: they carry meaning. */
    private static boolean emoji(int c) { return c >= 0x1F000; }

    static String tidy(String s) {
        int from = 0, to = s.length();
        while (from < to && !plain(s.codePointAt(from)) && !emoji(s.codePointAt(from))) from += Character.charCount(s.codePointAt(from));
        while (to > from && !plain(s.codePointBefore(to)) && !emoji(s.codePointBefore(to))) to -= Character.charCount(s.codePointBefore(to));
        String t = s.substring(from, to).replaceAll("[|\\u2500-\\u25FF]+", " ").replaceAll("\\s{2,}", " ").trim();
        return t.isEmpty() ? s.trim() : t;
    }

    /** The name to show: channels without decoration, films without the year, which stands with the facts. */
    static String title(Item i) { return i.live() ? tidy(i.name) : year(i.name).isEmpty() ? i.name : i.name.substring(0, i.name.length() - 6).trim(); }
    static String year(String name) { return name.length() > 7 && name.matches("(?s).*\\((19|20)\\d\\d\\)") ? name.substring(name.length() - 5, name.length() - 1) : ""; }

    /** Lists often hold headings dressed up as channels, such as "##### SPORT #####". */
    static boolean heading(String s) {
        String t = s.trim();
        return t.isEmpty() || line(t, true) && line(t, false);
    }
    private static boolean line(String t, boolean start) {
        int n = 0;
        for (int i = 0; i < t.length() && n < 3; i++) {
            char c = t.charAt(start ? i : t.length() - 1 - i);
            if (c == ' ') continue;
            if ("#=*-_~•·●|<>".indexOf(c) < 0 && !(c >= 0x2500 && c <= 0x25FF)) return false;
            n++;
        }
        return n > 1;
    }
}
