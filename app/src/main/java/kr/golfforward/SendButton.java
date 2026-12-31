package kr.golfforward;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 카톡 공유 화면의 '보내기' 버튼 글자 판별. (순수 자바 → 단위 테스트 가능) */
final class SendButton {

    static final int NOT_SEND = -1;

    // "보내기", "1 보내기", "보내기 1", "1명에게 보내기" 는 O / "보내기로 했어요" 같은 대화 미리보기는 X
    private static final Pattern P =
            Pattern.compile("^(?:(\\d+)\\s*(?:명에게|명|개)?\\s*)?(?:보내기|전송)(?:\\s*\\(?(\\d+)\\)?)?$");

    private SendButton() {}

    /** 보내기 버튼이 아니면 -1, 숫자가 없으면 0, 있으면 선택된 방 개수 */
    static int count(String label) {
        if (label == null) return NOT_SEND;
        Matcher m = P.matcher(label.replaceAll("[\\s\\u00A0\\u200B-\\u200F\\uFEFF]+", " ").trim());
        if (!m.matches()) return NOT_SEND;
        String n = m.group(1) != null ? m.group(1) : m.group(2);
        if (n == null) return 0;
        try { return Integer.parseInt(n); } catch (NumberFormatException e) { return NOT_SEND; }
    }
}
