# CloudChatApplication

CloudChat dùng **Spring Boot và Java 25** cho máy chủ, **MySQL 8** để lưu dữ liệu và **React và Vite** cho giao diện. Bạn có thể nhắn tin riêng, lập nhóm, gửi ảnh và chia sẻ tài liệu. Hướng dẫn dưới đây dành cho **Windows 10/11, PyCharm và PowerShell**.

## Chọn cách chạy

- **Chưa có backend chung** — làm bước 1 đến 5 để chạy cả MySQL, Spring Boot và frontend trên máy. Từng máy có dữ liệu riêng.
- **Đã có backend AWS của nhóm** — chỉ cần Git, Node.js và PyCharm. Clone theo bước 2, sau đó làm theo mục **Chỉ chạy frontend** bên dưới. Dùng URL do thành viên phụ trách AWS cung cấp.
- **Phụ trách triển khai** — xem [hướng dẫn AWS và Amazon RDS for MySQL](deploy/AWS.md). Tài liệu sử dụng các địa chỉ ví dụ. Repo không tạo tài nguyên cloud khi clone.

## 1. Cài công cụ

| Công cụ | Cách chọn | Kiểm tra trong PowerShell |
| --- | --- | --- |
| [Git for Windows](https://git-scm.com/install/windows) | Cài Git để tải và cập nhật mã nguồn | `git --version` |
| [JDK 25](https://adoptium.net/temurin/releases/?version=25) | Chọn Windows, **JDK 25**, đúng kiến trúc máy. Bật tùy chọn thêm vào PATH và đặt JAVA_HOME nếu trình cài đặt có hỏi. | `java -version` và `javac -version` đều phải hiện 25 |
| [Node.js](https://nodejs.org/en/download) | Chọn dòng **24.x** kèm npm | `node -v` và `npm.cmd -v` |
| [MySQL Community Server](https://dev.mysql.com/downloads/mysql/) và [MySQL Workbench](https://dev.mysql.com/downloads/workbench/) | MySQL 8.0.18 trở lên. Chạy dịch vụ máy chủ ở cổng 3306. | Mở Workbench, kết nối và chạy `SELECT VERSION();` |
| [PyCharm](https://www.jetbrains.com/pycharm/download/) | Dùng để mở thư mục và chạy hai tab Terminal | Mở được PyCharm |

Sau khi cài, đóng và mở lại PyCharm để nhận PATH mới. Máy cần Internet ở lần chạy đầu để tải các thư viện. Dự án có sẵn Maven Wrapper nên không cần cài Maven, Docker hay Python để làm theo hướng dẫn này.

## 2. Clone dự án và mở trong PyCharm

Mở **Windows PowerShell** từ menu Start. Nếu đã có một dự án đang mở trong PyCharm, có thể dùng tab PowerShell trong Terminal. Chạy lần lượt ba lệnh sau.

```powershell
Set-Location $HOME
git clone https://github.com/vhrqqx/CloudChatApplication.git
Set-Location .\CloudChatApplication
```

Trong PyCharm, chọn **File → Open** hoặc **Open** ở màn hình chào. Mở thư mục `CloudChatApplication` vừa tải trong thư mục người dùng. Có thể nhập `Get-Location` ở cửa sổ vừa clone để xem đường dẫn chính xác. Thư mục gốc phải chứa cả `backend`, `frontend` và `README.md`.

Nhấn **Alt + F12** để mở [Terminal của PyCharm](https://www.jetbrains.com/help/pycharm/terminal-emulator.html). Chọn **PowerShell** ở menu cạnh dấu **+**. Chạy bằng Terminal, không cần tạo môi trường Python hay bấm nút Run của Python.

### Chỉ chạy frontend khi đã có backend AWS

Trong Terminal PowerShell, thay URL mẫu bằng địa chỉ backend chung, không thêm `/api` hoặc `/ws`. Nếu đã cấu hình `VITE_API_BASE_URL` trong `frontend/.env.local` thì sửa dòng cũ thay vì tạo thêm một dòng.

```powershell
Set-Location "$HOME\CloudChatApplication\frontend"
npm.cmd ci
if (-not (Test-Path .env.local)) {
    Set-Content -Path .env.local -Encoding ascii -Value "VITE_API_BASE_URL=https://api.example.com"
}
npm.cmd run dev -- --strictPort
```

Mở [http://localhost:5173](http://localhost:5173). Backend chung cần cho phép origin `http://localhost:5173` cho cả API và WebSocket. Những lần sau chỉ chạy `npm.cmd run dev` trong `frontend` nếu cổng 5173 đang trống. Không đưa mật khẩu hoặc khóa bí mật vào frontend. Khi quay lại backend cục bộ, bỏ dòng `VITE_API_BASE_URL` và khởi động lại Vite.

## 3. Tạo database MySQL và khởi động backend

### Thiết lập một lần trên mỗi máy

1. Trong MySQL Workbench, kết nối với MySQL Server cục bộ bằng tài khoản có quyền tạo database và người dùng. Mở [deploy/mysql-local.sql](deploy/mysql-local.sql) rồi chạy các câu lệnh theo thứ tự. Nếu đã có người dùng `cloudchat` tại `localhost`, bỏ qua câu `CREATE USER` và dùng mật khẩu hiện có.
2. Lưu mật khẩu ngẫu nhiên ở kết quả `CREATE USER` ngay khi tạo. Tài khoản ứng dụng chỉ có quyền trong schema `cloudchatdb`. Nếu schema đã tồn tại và chứa dữ liệu khác, hãy chọn tên riêng trong SQL và `DB_NAME` trước khi chạy.
3. Trong tab PowerShell thứ nhất của PyCharm, chạy hai lệnh sau.

```powershell
Set-Location "$HOME\CloudChatApplication\backend\cloudChat"
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

4. Mở `backend/cloudChat/.env` trong PyCharm. Điền mật khẩu MySQL sau `DB_PASSWORD=` rồi lưu. Nếu mật khẩu chứa dấu gạch chéo ngược, viết mỗi dấu thành hai dấu vì Spring đọc tệp theo cú pháp Java Properties. Kiểm tra `DB_USERNAME=cloudchat`, `DB_HOST=127.0.0.1`, `DB_PORT=3306` và `DB_NAME=cloudchatdb`. Không chia sẻ tệp này.
5. Khi cập nhật từ bản cũ, giữ bản sao cấu hình ở ngoài Git. Đối chiếu với `.env.example`, bỏ `DB_URL` cũ trong cả tệp lẫn môi trường chạy nếu dùng cấu hình cục bộ. `DB_URL` có ưu tiên cao hơn host, port và tên database. Clone mã nguồn không sao chép dữ liệu thật.

### Tab 1 trong PyCharm

Tại thư mục `backend/cloudChat`, chạy lần lượt hai lệnh sau.

```powershell
.\mvnw.cmd -v
.\mvnw.cmd spring-boot:run
```

Kiểm tra Maven đang dùng Java 25. Đợi thấy **Tomcat started on port 8080** và **Started CloudChatApplication**. Giữ tab này chạy. Lần đầu có thể mất vài phút.

- Hibernate tạo các bảng khi khởi động. Trong Workbench, làm mới **Schemas** hoặc chạy `SHOW TABLES FROM cloudchatdb;`. Tin nhắn và tài khoản nằm trong MySQL. Nội dung tệp đính kèm cục bộ nằm tại `backend/cloudChat/local-data/uploads/`. Hãy sao lưu cả hai nơi.
- Khóa đăng nhập tạm thời được tạo mỗi lần khởi động backend. Cảnh báo `JWT_SECRET is not set` là bình thường khi chạy thử trên máy. Nếu khởi động lại, đăng nhập lại bằng tài khoản đã tạo.
- Đây là dữ liệu riêng trên máy. Tài khoản và tin nhắn trên bản web công khai không tự xuất hiện ở đây. Hai máy chạy hai backend riêng sẽ có hai bộ dữ liệu khác nhau.

## 4. Tab 2 — Khởi động giao diện với backend cục bộ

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

Sau đó chạy lại hai tab như trên. Nếu vừa cập nhật từ phiên bản khác, kiểm tra bước 3 trước khi bật backend. Nếu clone vào chỗ khác, thay `$HOME\CloudChatApplication` trong các lệnh bằng đường dẫn thực tế.

## 7. Xử lý lỗi thường gặp

| Hiện tượng | Cách xử lý |
| --- | --- |
| Không nhận `git`, `java`, `javac` hoặc `node` | Mở lại PyCharm sau khi cài. Kiểm tra PATH và chạy lại lệnh tương ứng ở bước 1. |
| Maven báo `release version 25 not supported` | Trong thư mục backend, chạy `.\mvnw.cmd -v`. Đặt JAVA_HOME trỏ tới thư mục JDK 25, không trỏ tới thư mục `bin`. Mở lại PyCharm. |
| Không thấy `mvnw.cmd` hoặc `package.json` | Kiểm tra `Get-Location`. Backend ở `backend\cloudChat`, frontend ở `frontend`. |
| PowerShell chặn `npm.ps1` | Dùng `npm.cmd` như các lệnh ở trên. |
| `Access denied for user` hoặc `Unknown database` | Kiểm tra tài khoản, mật khẩu và quyền trong Workbench. Xem lại bước 3 và đảm bảo không còn DB_URL cũ. |
| `Communications link failure` | Kiểm tra MySQL Server đang chạy và địa chỉ, cổng trong `.env` khớp với kết nối Workbench. |
| Báo cổng 8080 hoặc 5173 đang dùng | Kiểm tra có tab cũ đang chạy không. Dừng phiên CloudChat cũ bằng Ctrl + C trước khi chạy lại. |
| Trang mở được nhưng không đăng nhập hoặc gửi tin được | Kiểm tra tab 1 đã hiện `Started CloudChatApplication`. Mở đúng `http://localhost:5173` và đăng nhập lại nếu vừa khởi động lại backend. |
| Không gửi được tài liệu | Kiểm tra dung lượng, tệp rỗng và định dạng thực tế. Đổi tên ZIP thành DOCX không tạo ra tài liệu Word hợp lệ. |

## 8. Chạy kiểm thử bằng MySQL

Các bài kiểm thử tích hợp ghi dữ liệu mẫu. Backend dùng riêng schema `cloudchat_test` và tài khoản `cloudchat_test` trên MySQL cục bộ. Chỉ cần làm phần này nếu tham gia phát triển hoặc kiểm thử backend.

1. Mở [deploy/mysql-test.sql](deploy/mysql-test.sql) bằng Workbench, chạy một lần và lưu mật khẩu sinh ra. Tài khoản này chỉ có quyền trên schema kiểm thử. Đừng dùng tài khoản ứng dụng hoặc DB dùng chung.
2. Mở tab PowerShell mới. Khi được hỏi, nhập mật khẩu tài khoản kiểm thử. Nếu MySQL dùng cổng khác, đặt `$env:CLOUDCHAT_TEST_DB_PORT` trước khi chạy.

```powershell
Set-Location "$HOME\CloudChatApplication\backend\cloudChat"
$env:CLOUDCHAT_TEST_DB_PASSWORD=(Get-Credential -UserName cloudchat_test -Message "MySQL test").GetNetworkCredential().Password
.\mvnw.cmd test
```

3. Chạy lại trên cùng schema khi cần. Test sẽ tạo thêm bản ghi thử nghiệm. Đóng tab sau khi hoàn tất. Để kiểm tra giao diện, chạy trong tab PowerShell khác.

```powershell
Set-Location "$HOME\CloudChatApplication\frontend"
node --test src/lib/*.test.mjs
npm.cmd run build
```

## 9. Chuẩn bị đưa lên AWS

Xem [deploy/AWS.md](deploy/AWS.md) để cấu hình MySQL, quyền mạng, bộ lưu trữ tệp, địa chỉ API, WebSocket và kiểm tra sau khi triển khai. Tài khoản quản trị database, mật khẩu và dữ liệu người dùng phải ở ngoài Git.
