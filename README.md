# HP FPS Meter

Build trên điện thoại (không cần máy tính):
1. Tạo repo trống trên GitHub, upload toàn bộ thư mục này (kể cả thư mục .github).
2. Vào tab Actions -> "Build APK" -> Run workflow.
3. Xong tải file HP-FPS-apk ở mục Artifacts, giải nén ra file .apk và cài.

Build trên máy tính: mở thư mục bằng Android Studio -> Build > Build APK(s).

Dùng: cấp quyền "hiển thị trên ứng dụng khác" -> bật "Hiện đo FPS".
Tắt "Khoá vị trí" để kéo chữ FPS tới bất kỳ đâu, kéo xong bật khoá lại để chạm xuyên qua.
Bật "Dùng root" (cần su) để đo FPS thật của game đang mở; không bật thì chỉ hiện Hz màn hình.
