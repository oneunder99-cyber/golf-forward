package kr.golfforward;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GolfFilterTest {

    private final GolfFilter f = GolfFilter.defaults();

    private static final String EXAMPLE = "[Web발신]\n[오션비치골프&리조트]\n\n골프 예약이 완료되었습니다.\n\n"
            + "■ 예약자명: 홍길동님\n■ 예약일시: 2026-12-17(목)\n- 티오프시간: 08:01(BEACH) 캐디동반\n\n"
            + "https://www.oceanbeachcc.com/Facilities/Restaurant.asp\n\n이용해주셔서 감사합니다.\n☎ 예약실 054)730-9001~4";

    @Test public void exampleReservation() { assertTrue(f.matches(EXAMPLE)); }
    @Test public void ccAndBooking() { assertTrue(f.matches("[남서울CC] 부킹 확정 12/20 07:30 OUT")); }
    @Test public void cancel() { assertTrue(f.matches("[B 컨트리클럽] 예약이 취소되었습니다. 티업 08:00")); }
    @Test public void ccWithDots() { assertTrue(f.matches("레이크 C.C 예약 안내 1/3 06:40")); }

    @Test public void adExcluded() { assertFalse(f.matches("(광고)[남서울CC] 1월 그린피 특가 예약 오픈! 무료수신거부 080-123-4567")); }
    @Test public void dentist() { assertFalse(f.matches("[Web발신] 스마일치과 진료 예약 안내 12/18(금) 14:00")); }
    @Test public void cctv() { assertFalse(f.matches("[Web발신] CCTV 설치 방문 예약이 확정되었습니다.")); }
    @Test public void healthCheck() { assertFalse(f.matches("[GC녹십자의료재단] 건강검진 예약이 완료되었습니다.")); }
    @Test public void urlCcIgnored() { assertFalse(f.matches("호텔 예약 완료 https://www.oceanbeachcc.com")); }
    @Test public void golfWithoutReservation() { assertFalse(f.matches("내일 골프 몇 시에 출발해요?")); }
    @Test public void empty() { assertFalse(f.matches("")); assertFalse(f.matches(null)); }

    @Test public void normalizeIgnoresWebMarkAndSpaces() {
        assertEquals(GolfFilter.normalize("골프 예약\n완료"), GolfFilter.normalize("[Web발신]\n골프  예약 완료"));
    }

    @Test public void customWords() {
        GolfFilter g = new GolfFilter("라운드", "확정", "");
        assertTrue(g.matches("라운드 확정"));
        assertFalse(g.matches("골프 예약"));
    }
}
