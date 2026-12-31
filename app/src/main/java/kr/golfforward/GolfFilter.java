package kr.golfforward;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 골프장 예약 문자인지 판단한다. (안드로이드 코드 없이 순수 자바 → 단위 테스트 가능)
 *
 * 규칙: 제외 단어가 하나라도 있으면 X
 *       아니면 "예약 단어" 1개 이상 + "골프 단어" 1개 이상 있으면 O
 *
 * 영어로만 된 단어(CC, C.C, booking 등)는 대소문자 구분 없이 찾되,
 * 앞뒤에 다른 영어 글자가 붙어 있으면 무시한다. (예: CCTV, oceanbeachcc 는 CC 로 안 봄)
 */
public final class GolfFilter {

    public static final String DEFAULT_GOLF =
            "골프, 티오프, 티 오프, 티업, 티타임, 컨트리클럽, 컨트리 클럽, CC, C.C, 캐디, 그린피, 라운딩, 라운드";
    public static final String DEFAULT_REQUIRED =
            "예약, 부킹, booking, reservation";
    public static final String DEFAULT_EXCLUDE =
            "(광고), 무료수신거부, 무료거부, 수신거부, 수신 거부";

    private final List<String> golf;
    private final List<String> required;
    private final List<String> exclude;

    public GolfFilter(String golfCsv, String requiredCsv, String excludeCsv) {
        this.golf = parse(golfCsv);
        this.required = parse(requiredCsv);
        this.exclude = parse(excludeCsv);
    }

    public static GolfFilter defaults() {
        return new GolfFilter(DEFAULT_GOLF, DEFAULT_REQUIRED, DEFAULT_EXCLUDE);
    }

    /** "a, b\nc" → [a, b, c] */
    public static List<String> parse(String csv) {
        if (csv == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (String s : csv.split("[,\\n]")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    public boolean matches(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        if (containsAny(text, exclude)) return false;
        return containsAny(text, required) && containsAny(text, golf);
    }

    private static boolean containsAny(String text, List<String> words) {
        for (String w : words) {
            if (contains(text, w)) return true;
        }
        return false;
    }

    static boolean contains(String text, String word) {
        if (word.isEmpty()) return false;
        if (!isAsciiWord(word)) return text.contains(word);

        String t = text.toLowerCase(Locale.ROOT);
        String w = word.toLowerCase(Locale.ROOT);
        int from = 0;
        while (true) {
            int i = t.indexOf(w, from);
            if (i < 0) return false;
            int end = i + w.length();
            boolean leftOk = i == 0 || !isAsciiLetter(t.charAt(i - 1));
            boolean rightOk = end >= t.length() || !isAsciiLetter(t.charAt(end));
            if (leftOk && rightOk) return true;
            from = i + 1;
        }
    }

    private static boolean isAsciiWord(String w) {
        boolean hasLetter = false;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (isAsciiLetter(c)) hasLetter = true;
            else if (c != '.' && c != ' ') return false;
        }
        return hasLetter;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    /** 중복 판단용 키. 문자/알림톡의 [Web발신] 표기와 공백 차이를 무시한다. (보낼 때는 원문 그대로) */
    public static String normalize(String text) {
        if (text == null) return "";
        return text.replace("[Web발신]", "").replaceAll("\\s+", "");
    }
}
