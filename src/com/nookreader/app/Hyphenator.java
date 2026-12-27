package com.nookreader.app;

import java.util.ArrayList;

public final class Hyphenator {

    private static final String RU_VOWELS = "аеёиоуыэюяАЕЁИОУЫЭЮЯ";
    private static final String RU_CONSONANTS = "бвгджзклмнпрстфхцчшщБВГДЖЗКЛМНПРСТФХЦЧШЩ";
    private static final String RU_SPECIAL = "йъьЙЪЬ";
    private static final String EN_VOWELS = "aeiouyAEIOUY";

    private static boolean isRuVowel(char c) { return RU_VOWELS.indexOf(c) >= 0; }
    private static boolean isRuConsonant(char c) { return RU_CONSONANTS.indexOf(c) >= 0; }
    private static boolean isRuSpecial(char c) { return RU_SPECIAL.indexOf(c) >= 0; }
    private static boolean isRuLetter(char c) { return isRuVowel(c) || isRuConsonant(c) || isRuSpecial(c); }
    private static boolean isEnVowel(char c) { return EN_VOWELS.indexOf(c) >= 0; }
    private static boolean isEnLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    public static int[] findBreakPoints(String word) {
        if (word == null) return new int[0];
        int len = word.length();
        if (len < 4) return new int[0];

        int start = 0;
        while (start < len && !Character.isLetter(word.charAt(start))) start++;
        int end = len - 1;
        while (end >= start && !Character.isLetter(word.charAt(end))) end--;

        int coreLen = end - start + 1;
        if (coreLen < 4) return new int[0];

        boolean hasRu = false;
        boolean hasEn = false;
        for (int i = start; i <= end; i++) {
            char c = word.charAt(i);
            if (isRuLetter(c)) hasRu = true;
            else if (isEnLetter(c)) hasEn = true;
            else return new int[0];
        }

        ArrayList<Integer> pts = new ArrayList<Integer>();
        if (hasRu && !hasEn) {
            for (int i = end - 1; i >= start + 2; i--) {
                if (!hasRuVowel(word, start, i) || !hasRuVowel(word, i, end + 1)) continue;
                char prev = word.charAt(i - 1);
                char next = word.charAt(i);
                if (isRuSpecial(next)) continue;
                boolean valid = false;
                if (isRuSpecial(prev)) {
                    valid = true;
                } else if (isRuVowel(prev) && isRuConsonant(next)) {
                    valid = true;
                } else if (isRuConsonant(prev) && isRuConsonant(next)) {
                    valid = true;
                } else if (isRuVowel(prev) && isRuVowel(next)) {
                    valid = true;
                }
                if (valid) {
                    pts.add(Integer.valueOf(i));
                }
            }
        } else if (hasEn && !hasRu) {
            for (int i = end - 1; i >= start + 2; i--) {
                if (!hasEnVowel(word, start, i) || !hasEnVowel(word, i, end + 1)) continue;
                char prev = word.charAt(i - 1);
                char next = word.charAt(i);
                if (isEnVowel(prev) && !isEnVowel(next)) {
                    pts.add(Integer.valueOf(i));
                } else if (!isEnVowel(prev) && !isEnVowel(next) && prev == next) {
                    pts.add(Integer.valueOf(i));
                }
            }
        }

        int[] res = new int[pts.size()];
        for (int i = 0; i < pts.size(); i++) {
            res[i] = pts.get(i).intValue();
        }
        return res;
    }

    private static boolean hasRuVowel(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (isRuVowel(s.charAt(i))) return true;
        }
        return false;
    }

    private static boolean hasEnVowel(String s, int from, int to) {
        for (int i = from; i < to; i++) {
            if (isEnVowel(s.charAt(i))) return true;
        }
        return false;
    }
}
