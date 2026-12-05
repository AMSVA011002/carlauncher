package lk.vezel.console.nav;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import lk.vezel.console.nav.LankaMap.Place;
import lk.vezel.console.nav.LankaRegion.Point;

/** Matches only indexed OSM labels and mapped addresses; no online suggestions or invented house numbers. */
final class LankaSearch {
    private static final int LIMIT = 12, NO = 4;
    private static final char ALIAS = '\u001f';

    private LankaSearch() {}

    static List<Place> find(String input, Point near, Place[] places, Place[] towns, String[] keys) {
        List<Place> out = new ArrayList<>(LIMIT);
        if (input == null || input.length() > 160) return out;
        String[] parts = input.trim().split(",", 2);
        if (parts.length == 2) {
            try {
                Point p = Point.of(Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim()));
                if (p != null && p.covered()) out.add(Place.pin(p));
                return out; // Geographic coordinates never fall through to name search.
            } catch (NumberFormatException ignored) { /* A place query can include a city after a comma. */ }
        }
        String query = key(parts[0]);
        if (query.isEmpty()) return out;
        String[] tokens = query.split(" ");
        if (tokens.length > 16) return out;
        String area = parts.length == 2 ? key(parts[1]) : "";
        String[] areaTokens = area.isEmpty() ? new String[0] : area.split(" ");
        if (areaTokens.length > 10) return out;
        List<Place> cities = new ArrayList<>();
        if (areaTokens.length > 0) {
            for (Place town : towns) {
                if (match(area, areaTokens, keys[town.name], keys[town.firstAlias], keys[town.secondAlias], "") <= 2) {
                    cities.add(town);
                    if (cities.size() >= 64) break; // Bound broad/ambiguous locality searches too.
                }
            }
        }
        double[] scores = new double[LIMIT];
        for (int at = 0; at < places.length; at++) {
            if ((at & 8191) == 0 && Thread.currentThread().isInterrupted()) return new ArrayList<>(0);
            Place p = places[at];
            int matched = match(query, tokens, keys[p.name], keys[p.firstAlias], keys[p.secondAlias], area.isEmpty() ? keys[p.area] : "");
            if (matched == NO) continue;
            double localityCost = 0;
            if (areaTokens.length > 0 && !containsAll(keys[p.area], areaTokens)) {
                float best = Float.POSITIVE_INFINITY;
                for (Place city : cities) {
                    float distance = LankaRegion.meters(p.point, city.point);
                    float limit = city.rank == 0 ? 15_000 : city.rank == 1 ? 8_000 : 4_000;
                    if (distance <= limit) best = Math.min(best, distance);
                }
                if (Float.isInfinite(best)) continue;
                localityCost = 14_000 + best;
            }
            double distance = near == null ? 0 : Math.min(170_000, LankaRegion.meters(p.point, near));
            // Exact names are preferred; proximity distinguishes duplicates without overriding spelling.
            double score = matched * 300_000.0 + localityCost + p.rank * 1_000.0 + distance * .33;
            int i = 0;
            while (i < out.size() && scores[i] <= score) i++;
            if (i >= LIMIT) continue;
            int duplicate = -1;
            for (int j = 0; j < out.size(); j++) {
                Place old = out.get(j);
                if (p.name == old.name && p.rank == old.rank && LankaRegion.meters(p.point, old.point) < (p.rank == 5 ? 1800 : 130)) {
                    duplicate = j; break;
                }
            }
            if (duplicate >= 0) {
                if (duplicate < i) continue;
                out.remove(duplicate);
                System.arraycopy(scores, duplicate + 1, scores, duplicate, out.size() - duplicate);
            }
            if (out.size() == LIMIT) out.remove(LIMIT - 1);
            if (i < out.size()) System.arraycopy(scores, i, scores, i + 1, out.size() - i);
            scores[i] = score; out.add(i, p);
        }
        return out;
    }

    private static int match(String query, String[] terms, String primary, String a, String b, String context) {
        int score = matchLabels(query, terms, primary, context);
        if (score == 0) return 0;
        score = Math.min(score, matchLabels(query, terms, a, context));
        return score == 0 ? 0 : Math.min(score, matchLabels(query, terms, b, context));
    }

    private static int matchLabels(String query, String[] tokens, String label, String context) {
        int best = NO;
        for (int start = 0; start < label.length();) {
            int end = label.indexOf(ALIAS, start);
            if (end < 0) end = label.length();
            if (end - start == query.length() && label.regionMatches(start, query, 0, query.length())) return 0;
            if (term(label, query, start, end, false)) best = Math.min(best, 1);
            if (best > 1) {
                int score = 2;
                boolean nameMatch = false;
                for (int i = 0; i < tokens.length; i++) {
                    String token = tokens[i];
                    if (term(label, token, start, end, false)) { nameMatch = true; continue; }
                    if (term(context, token, 0, context.length(), false)) continue;
                    // Never expand a partly typed number to different addresses.
                    if (i == tokens.length - 1 && token.length() >= 2 && !hasDigit(token) && term(label, token, start, end, true)) {
                        nameMatch = true; score = 3;
                    } else score = NO;
                    break;
                }
                if (nameMatch) best = Math.min(best, score);
            }
            start = end + 1;
        }
        return best;
    }

    private static boolean containsAll(String label, String[] tokens) {
        for (String token : tokens) if (!term(label, token, 0, label.length(), false)) return false;
        return true;
    }

    private static boolean term(String label, String word, int start, int limit, boolean prefix) {
        for (int i = label.indexOf(word, start); i >= start && i + word.length() <= limit; i = label.indexOf(word, i + 1)) {
            int end = i + word.length();
            if ((i == start || boundary(label.charAt(i - 1))) && (prefix || end == limit || boundary(label.charAt(end)))) return true;
        }
        return false;
    }

    private static boolean boundary(char c) { return c == ' ' || c == ALIAS; }

    private static boolean hasDigit(String word) {
        for (int i = 0; i < word.length(); i++) if (Character.isDigit(word.charAt(i))) return true;
        return false;
    }

    static String labelKey(String text) { return key(text, true); }
    private static String key(String text) { return key(text, false); }

    private static String key(String text, boolean aliases) {
        String normalized = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder key = new StringBuilder(normalized.length());
        char separator = 0;
        int previous = -1;
        for (int i = 0; i < normalized.length();) {
            int cp = normalized.codePointAt(i); i += Character.charCount(cp);
            int type = Character.getType(cp);
            if (Character.isLetterOrDigit(cp) || type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                if (separator != 0 && key.length() > 0) key.append(separator);
                key.appendCodePoint(cp); separator = 0;
            } else if (cp == 0x200c || cp == 0x200d) {
                continue; // Optional Sinhala/Tamil joiners should not change a match.
            } else if (aliases && (cp == '·' || cp == ';')) {
                separator = ALIAS;
            } else if ((cp == '/' || type == Character.DASH_PUNCTUATION) && Character.isDigit(previous)
                    && i < normalized.length() && Character.isLetterOrDigit(normalized.codePointAt(i))) {
                key.append(cp == '/' ? '/' : '-'); // 12/1 is not the same address as 12 or 1.
            } else if (separator != ALIAS) separator = ' ';
            previous = cp;
        }
        return key.toString();
    }
}
