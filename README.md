# CloudChatApplication

CloudChat dùng **Spring Boot và Java 25** cho máy chủ, **React và Vite** cho giao diện. Bạn có thể nhắn tin riêng, lập nhóm, gửi ảnh và chia sẻ tài liệu. Hướng dẫn dưới đây dành cho **Windows 10/11, PyCharm và PowerShell**.

> **Chạy lần đầu** — Cài công cụ, clone dự án, mở thư mục trong PyCharm rồi chạy hai tab Terminal ở bước 3 và 4. Truy cập [http://localhost:5173](http://localhost:5173). Những lần sau chỉ cần làm theo bước 6.

## 1. Cài công cụ

| Công cụ | Cách chọn | Kiểm tra trong PowerShell |
| --- | --- | --- |
| [Git for Windows](https://git-scm.com/install/windows) | Cài Git để tải và cập nhật mã nguồn | `git --version` |
| [JDK 25](https://adoptium.net/temurin/releases/?version=25) | Chọn Windows, **JDK 25**, đúng kiến trúc máy. Bật tùy chọn thêm vào PATH và đặt JAVA_HOME nếu trình cài đặt có hỏi. | `java -version` và `javac -version` đều phải hiện 25 |
| [Node.js](https://nodejs.org/en/download) | Chọn dòng **24.x** kèm npm | `node -v` và `npm.cmd -v` |
| [PyCharm](https://www.jetbrains.com/pycharm/download/) | Dùng để mở thư mục và chạy hai tab Terminal | Mở được PyCharm |

Sau khi cài, đóng và mở lại PyCharm để nhận PATH mới. Máy cần Internet ở lần chạy đầu để tải các thư viện. Dự án có sẵn Maven Wrapper và H2 nên không cần cài Maven, PostgreSQL, Docker hay Python để làm theo hướng dẫn này.

## 2. Clone và mở dự án

Mở **Windows PowerShell** từ menu Start. Nếu đã có một dự án đang mở trong PyCharm, có thể dùng tab PowerShell trong Terminal. Chạy lần lượt ba lệnh sau.

```powershell
Set-Location $HOME
git clone https://github.com/vhrqqx/CloudChatApplication.git
Set-Location .\CloudChatApplication
```

Trong PyCharm, chọn **File → Open** hoặc **Open** ở màn hình chào. Mở thư mục `CloudChatApplication` vừa tải trong thư mục người dùng. Có thể nhập `Get-Location` ở cửa sổ vừa clone để xem đường dẫn chính xác. Thư mục gốc phải chứa cả `backend`, `frontend` và `README.md`.

Nhấn **Alt + F12** để mở [Terminal của PyCharm](https://www.jetbrains.com/help/pycharm/terminal-emulator.html). Chọn **PowerShell** ở menu cạnh dấu **+**. Chạy bằng Terminal, không cần tạo môi trường Python hay bấm nút Run của Python.

## 3. Tab 1 — Khởi động máy chủ

Dán khối lệnh dưới đây vào tab PowerShell đầu tiên. Dòng `if` chỉ tạo cấu hình khi chưa có tệp `.env`.

```powershell
Set-Location "$HOME\CloudChatApplication\backend\cloudChat"
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
.\mvnw.cmd -v
.\mvnw.cmd spring-boot:run
```

Kiểm tra Maven đang dùng Java 25. Đợi thấy **Tomcat started on port 8080** và **Started CloudChatApplication**. Giữ tab này chạy. Lần đầu có thể mất vài phút.

- Cấu hình mẫu tạo cơ sở dữ liệu H2 tại `backend/cloudChat/local-data/cloudchat.mv.db` và lưu tệp ở `backend/cloudChat/local-data/uploads/`. Không xóa thư mục `local-data` nếu muốn giữ tài khoản, lịch sử và tệp.
- Khóa đăng nhập tạm thời được tạo mỗi lần khởi động backend. Cảnh báo `JWT_SECRET is not set` là bình thường khi chạy thử trên máy. Nếu khởi động lại, đăng nhập lại bằng tài khoản đã tạo.
- Đây là dữ liệu riêng trên máy. Tài khoản và tin nhắn trên bản web công khai không tự xuất hiện ở đây. Hai máy chạy hai backend riêng sẽ có hai bộ dữ liệu khác nhau.

## 4. Tab 2 — Khởi động giao diện

Trong Terminal của PyCharm, bấm **+** mở tab PowerShell thứ hai. Để tab 1 tiếp tục chạy.

```powershell
Set-Location "$HOME\CloudChatApplication\frontend"
npm.cmd ci
npm.cmd run dev -- --strictPort
```

Khi thấy **Local** kèm địa chỉ, mở **[http://localhost:5173](http://localhost:5173)** trong trình duyệt. Cổng 8080 dành cho backend. Vite chuyển tiếp các yêu cầu API và WebSocket tới backend. Giữ cả hai tab chạy trong lúc dùng.

## 5. Thử nhắn tin và chia sẻ tệp

1. Bấm **Tạo tài khoản**, nhập tên, email và mật khẩu từ 8 đến 72 ký tự. Chọn ảnh có sẵn hoặc chọn ảnh trên máy, kéo để căn và điều chỉnh độ phóng rồi lưu.
2. Mở cửa sổ ẩn danh trên cùng máy, vào cùng địa chỉ và đăng ký tài khoản thứ hai bằng email khác. Có thể dùng `an@example.test` và `binh@example.test` để thử.
3. Tại tài khoản thứ nhất, mở **Thêm bạn**, tìm theo tên hoặc email đầy đủ của tài khoản thứ hai và gửi lời mời. Chuyển sang cửa sổ thứ hai để chấp nhận.
4. Mở cuộc trò chuyện từ danh bạ. Gõ tin rồi nhấn **Enter** để gửi, **Shift + Enter** để xuống dòng. Kiểm tra tin xuất hiện ở cửa sổ còn lại. Dùng menu của tin để trả lời, thả cảm xúc, chuyển tiếp hoặc thu hồi tin của mình.
5. Bấm **kẹp giấy**, chọn một hoặc nhiều tệp rồi bấm gửi. Thử ảnh, Word (`.doc`, `.docx`), Excel (`.xls`, `.xlsx`), `.csv`, `.zip`, `.pdf` hoặc `.txt`. Mỗi tệp tối đa **50 MB**. Ở cửa sổ nhận, bấm nút tải xuống và mở tệp để kiểm tra.
6. Để thử chat nhóm, thêm bạn và dùng dấu **+** ở danh sách cuộc trò chuyện để tạo nhóm, chọn thành viên rồi đặt tên. Trong nhóm có thể nhắc tên, tạo bình chọn và giao việc.
7. Bấm ảnh đại diện của mình để mở **Hồ sơ & Cài đặt**, đổi ảnh, tên hiển thị, giao diện hoặc đăng xuất.

## 6. Dừng, chạy lại và cập nhật

**Dừng ứng dụng** bằng cách nhấn **Ctrl + C** lần lượt trong tab giao diện rồi tab máy chủ. Nếu Windows hỏi có kết thúc tác vụ hay không, nhập `Y` và nhấn Enter.

**Chạy lại** bằng hai tab PowerShell. Không cần clone lại hay tạo lại `.env`.

Tab 1

```powershell
Set-Location "$HOME\CloudChatApplication\backend\cloudChat"
.\mvnw.cmd spring-boot:run
```

Tab 2

```powershell
Set-Location "$HOME\CloudChatApplication\frontend"
npm.cmd run dev -- --strictPort
```

**Lấy bản mới từ GitHub** sau khi dừng cả hai tab. Nếu có sửa mã trên máy, lưu các thay đổi của mình trước khi cập nhật. Chạy từng lệnh, dừng lại nếu Git báo lỗi.

```powershell
Set-Location "$HOME\CloudChatApplication"
git status
git pull --ff-only origin main
Set-Location .\frontend
npm.cmd ci
```

Sau đó chạy lại hai tab như trên. Nếu clone vào chỗ khác, thay `$HOME\CloudChatApplication` trong các lệnh bằng đường dẫn thực tế.

## 7. Xử lý lỗi thường gặp

| Hiện tượng | Cách xử lý |
| --- | --- |
| Không nhận `git`, `java`, `javac` hoặc `node` | Mở lại PyCharm sau khi cài. Kiểm tra PATH và chạy lại lệnh tương ứng ở bước 1. |
| Maven báo `release version 25 not supported` | Trong thư mục backend, chạy `.\mvnw.cmd -v`. Đặt JAVA_HOME trỏ tới thư mục JDK 25, không trỏ tới thư mục `bin`. Mở lại PyCharm. |
| Không thấy `mvnw.cmd` hoặc `package.json` | Kiểm tra `Get-Location`. Backend ở `backend\cloudChat`, frontend ở `frontend`. |
| PowerShell chặn `npm.ps1` | Dùng `npm.cmd` như các lệnh ở trên. |
| Backend cố kết nối PostgreSQL ở cổng 5432 | Kiểm tra `.env` nằm cùng cấp `pom.xml` và có dòng `DB_URL=jdbc:h2:file:./local-data/cloudchat;MODE=PostgreSQL`. Kiểm tra cả biến môi trường DB_URL có sẵn trên máy rồi khởi động lại backend. |
| Báo cổng 8080 hoặc 5173 đang dùng, hoặc H2 bị khóa | Kiểm tra có tab cũ đang chạy không. Dừng phiên CloudChat cũ bằng Ctrl + C trước khi chạy lại. |
| Trang mở được nhưng không đăng nhập hoặc gửi tin được | Kiểm tra tab 1 đã hiện `Started CloudChatApplication`. Mở đúng `http://localhost:5173` và đăng nhập lại nếu vừa khởi động lại backend. |
| Không gửi được tài liệu | Kiểm tra dung lượng, tệp rỗng và định dạng thực tế. Đổi tên ZIP thành DOCX không tạo ra tài liệu Word hợp lệ. |

> **Phạm vi cấu hình** — Tệp `.env.example` dùng cho chạy thử cục bộ. Không dùng cấu hình H2 này cho dịch vụ công khai. Không đưa `.env`, dữ liệu cá nhân hoặc khóa truy cập vào Git.
