package kr.golfforward;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** 업데이트 설치 결과. 폰이 확인을 요구하면 알림을 띄워서 한 번 누르면 설치되게 한다. */
public class InstallResultReceiver extends BroadcastReceiver {

    private static final String CHANNEL = "updates";

    @Override
    public void onReceive(Context c, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                showPrompt(c, confirm);
                try { c.startActivity(confirm); } catch (Exception ignored) {}
            }
            Prefs.log(c, "업데이트 설치 확인 필요 → 알림이나 화면에서 '업데이트'를 눌러 주세요");
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            Prefs.log(c, "✅ 업데이트 설치 완료");
        } else {
            String msg = String.valueOf(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            if (msg.contains("Session destroyed")) return;   // 우리가 정리한 이전 설치 작업
            if (msg.contains("Session files in use") && Updater.retryInstall(c)) {
                Prefs.log(c, "폰이 설치 파일을 검사 중이라 잠시 뒤 다시 설치해요");
                return;
            }
            Prefs.log(c, "❌ 업데이트 설치 실패 → [브라우저로 받아서 설치]를 눌러 주세요 (" + msg + ")");
        }
    }

    private static void showPrompt(Context c, Intent confirm) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "업데이트", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent pi = PendingIntent.getActivity(c, 1, confirm,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("골프예약 전달기 새 버전")
                .setContentText("눌러서 업데이트를 설치하세요")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        try { nm.notify(1001, n); } catch (Exception ignored) {}
    }
}
