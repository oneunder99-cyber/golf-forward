package kr.golfforward;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class SendButtonTest {
    @Test public void withCount() {
        assertEquals((Object) 1, SendButton.count("1 보내기"));
        assertEquals((Object) 1, SendButton.count("1보내기"));
        assertEquals((Object) 2, SendButton.count("2 보내기"));
        assertEquals((Object) 1, SendButton.count("보내기 1"));
        assertEquals((Object) 1, SendButton.count("1\u00A0보내기"));
        assertEquals((Object) 1, SendButton.count("1\n보내기"));
    }
    @Test public void withoutCount() {
        assertEquals((Object) 0, SendButton.count("보내기"));
        assertEquals((Object) 0, SendButton.count(" 전송 "));
    }
    @Test public void chatPreviewsAreNotButtons() {
        for (String s : new String[]{"확인", "확인했습니다", "보내기로 했어요", "1월 5일 보내기", "전송 완료", "", null})
            assertEquals((Object) SendButton.NOT_SEND, SendButton.count(s));
    }
}
