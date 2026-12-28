# CloudChat trên AWS với MySQL

Đây là hướng dẫn bàn giao. Repo chứa mã nguồn, Dockerfile và các mẫu cấu hình. Người phụ trách AWS cần cấp tài nguyên và cấu hình tên miền riêng. Các lệnh dưới đây chỉ tạo bản dựng trên máy.

## 1. Sơ đồ kết nối

Trình duyệt → HTTPS và WSS → backend Spring Boot → Amazon RDS for MySQL. Chỉ backend kết nối database. Các máy trong nhóm dùng chung một URL backend. Giao diện tĩnh có thể được phân phối qua CloudFront.

Ban đầu nên chạy một bản backend. Bộ chuyển tiếp STOMP hiện ở trong tiến trình Java. Trước khi tăng số bản chạy, cần giải quyết đồng bộ WebSocket giữa các tiến trình.

## 2. Database và quyền

1. Tạo **Amazon RDS for MySQL** phiên bản 8.x phù hợp khu vực, trong mạng riêng. Cấu hình [security group của RDS](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/Overview.RDSSecurityGroups.html) chỉ cho phép cổng MySQL từ backend và đường quản trị nội bộ cần thiết. Không công khai 3306 ra Internet.
2. Tạo database `cloudchatdb` với `utf8mb4`, collation `utf8mb4_0900_as_cs` để hỗ trợ tiếng Việt, emoji và phân biệt chính xác mã định danh. Nếu đã tạo database khi khởi tạo RDS, kiểm tra bằng `SHOW CREATE DATABASE cloudchatdb;` trước khi sinh bảng.
3. Tạo tài khoản ứng dụng giới hạn theo nguồn truy cập thực tế của backend. Script [mysql-local.sql](mysql-local.sql) dành riêng cho tài khoản tại localhost. Trên RDS, cấp quyền cho đúng tài khoản mạng riêng. Lần đầu Hibernate cần `CREATE, ALTER, INDEX, REFERENCES` trên schema bên cạnh `SELECT, INSERT, UPDATE, DELETE`. Khi đã xác nhận cấu trúc, có thể dùng `JPA_DDL_AUTO=validate` và tài khoản chỉ có quyền dữ liệu.
4. Dùng [chứng chỉ CA của RDS](https://docs.aws.amazon.com/AmazonRDS/latest/UserGuide/UsingWithRDS.SSL.html) cho truststore của JVM chạy ứng dụng. Đặt tên máy chủ trong JDBC bằng endpoint RDS đầy đủ để [Connector/J xác minh máy chủ](https://dev.mysql.com/doc/connector-j/en/connector-j-reference-using-ssl.html). Không dùng địa chỉ IP thay cho hostname khi xác minh chứng chỉ.

## 3. Backend

Từ thư mục gốc của repo, chọn một trong hai cách đóng gói.

```powershell
docker build -t cloudchat-backend:local .\backend\cloudChat
```

Hoặc dùng JDK 25 và Maven Wrapper sau khi đã chạy bộ kiểm thử riêng trong README.

```powershell
Set-Location .\backend\cloudChat
.\mvnw.cmd -DskipTests package
```

Chạy image hoặc JAR trên dịch vụ AWS do nhóm chọn. Đưa bí mật vào trình quản lý bí mật của môi trường triển khai. Không sao chép tệp `.env` của máy cá nhân lên máy chủ.

| Biến backend | Cách đặt |
| --- | --- |
| `DB_URL` | `jdbc:mysql://RDS_ENDPOINT:3306/cloudchatdb?sslMode=VERIFY_IDENTITY&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true`. Thay RDS_ENDPOINT và cổng theo máy chủ thật. |
| `DB_USERNAME`, `DB_PASSWORD` | Tài khoản MySQL riêng của ứng dụng. |
| `JPA_DDL_AUTO` | `update` khi khởi tạo database trống. Kiểm tra kỹ trước khi chạy trên database có dữ liệu. |
| `JWT_SECRET` | Khóa ngẫu nhiên ổn định, mã hóa Base64, ít nhất 32 byte sau giải mã. Khi tạo khóa mới, các phiên cũ phải đăng nhập lại. |
| `PORT` | `8080` theo Dockerfile. Backend trong container phải nhận được kết nối từ bộ cân bằng tải. |
| `CORS_ALLOWED_ORIGINS` | Origin giao diện thật, ví dụ `https://chat.example.com`. Nếu cho phép giao diện chạy trên máy thành viên, thêm `,http://localhost:5173`. Không thêm đường dẫn hoặc dấu gạch chéo cuối. |
| `STORAGE_TYPE` | Xem ba lựa chọn bên dưới (`s3`, `r2` hoặc `local`). |

### Ảnh và tệp

MySQL lưu tài khoản, ảnh đại diện, nội dung chat, quyền và thông tin tệp đính kèm. Nội dung tệp đính kèm nằm trong kho tệp. Chọn một cấu hình cho backend.

- `STORAGE_TYPE=s3` để lưu trực tiếp trên Amazon S3, với `AWS_REGION` (ví dụ `ap-southeast-1` hoặc `us-east-1`) và `AWS_S3_BUCKET`. Bật **Block all public access** cho bucket vì mọi yêu cầu tải lên/tải xuống đều đi qua backend đã xác thực.
  - Cách an toàn nhất trên EC2 là gắn **IAM Role** có quyền `s3:PutObject`, `s3:GetObject`, `s3:DeleteObject` trên `arn:aws:s3:::<bucket>/attachments/*` và để trống `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` (SDK tự dùng `DefaultCredentialsProvider`).
  - Nếu cần dùng khóa tĩnh (ví dụ khi thử nghiệm ngoài EC2 hoặc dùng phiên tạm), đặt cả `AWS_ACCESS_KEY_ID` và `AWS_SECRET_ACCESS_KEY` (và `AWS_SESSION_TOKEN` nếu dùng khóa tạm STS).
  - Nếu EC2 chạy trong **Private Subnet**, tạo thêm **VPC Gateway Endpoint cho S3** (miễn phí) để EC2 gọi S3 qua mạng nội bộ AWS mà không cần NAT Gateway.
- `STORAGE_TYPE=r2` nếu nhóm giữ kho Cloudflare R2, với `R2_ACCOUNT_ID`, `R2_BUCKET`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`.
- `STORAGE_TYPE=local` và `APP_STORAGE_ROOT=/data/uploads` với ổ lưu trữ bền vững được gắn vào container và có quyền ghi cho UID 1001. Sao lưu cùng database. Không để tệp chỉ trên lớp ghi tạm của container.

#### Thiết lập nhanh S3 trên AWS Academy (Learner Lab)

1. Tạo S3 bucket ở region **`us-east-1`** (trùng region EC2) và giữ nguyên **Block all public access = ON**.
2. Gắn IAM Role có sẵn của Learner Lab cho EC2 để không phải cập nhật lại session token sau mỗi phiên 4 tiếng: vào **EC2 → chọn instance → Actions → Security → Modify IAM role → chọn `LabInstanceProfile` (hoặc `LabRole`) → Update IAM role**.
3. Nếu EC2 nằm trong **Private Subnet**, vào **VPC → Endpoints → Create endpoint**, chọn dịch vụ **`com.amazonaws.us-east-1.s3`** (loại **Gateway**, miễn phí) và gắn vào Route Table của Private Subnet.
4. Trên EC2, đặt 3 biến môi trường sau cho backend (để trống `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` để SDK tự nhận `LabRole`):

```properties
STORAGE_TYPE=s3
AWS_REGION=us-east-1
AWS_S3_BUCKET=<ten-bucket-cua-nhom>
```

5. Khởi động lại backend, gửi thử một tệp trong chat rồi mở S3 bucket kiểm tra tệp mới xuất hiện trong tiền tố `attachments/` và tải lại được ở phía người nhận.
6. Nếu muốn chạy thử backend trên máy cá nhân nối thẳng lên S3 của AWS Academy, sao chép thêm `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY` và `AWS_SESSION_TOKEN` từ mục **AWS Details** vào tệp `.env` cục bộ (không commit lên Git).

Nếu nhóm muốn giữ dữ liệu hệ thống cũ, cần nhập bản sao đã kiểm chứng vào database đích trước khi chuyển người dùng. Giữ nguyên ID, mốc thời gian, thông tin đăng nhập, quyền thành viên, phản ứng, phiếu, ảnh đại diện và khóa đối tượng của tệp. Kiểm tra số hàng từng bảng, bộ đếm tự tăng và tải lại tệp thật. Clone Git hoặc bật `update` chỉ cung cấp mã và cấu trúc bảng.

## 4. Frontend và định tuyến

Từ thư mục gốc, chạy trong PowerShell. Thay URL mẫu bằng địa chỉ HTTPS thực của backend trước khi dựng.

```powershell
Set-Location .\frontend
npm.cmd ci
$env:VITE_API_BASE_URL="https://api.example.com"
npm.cmd run build
```

Triển khai nội dung `frontend/dist`. Biến trên chỉ gồm origin, không thêm `/api/v1` hoặc `/ws`. Khi đổi tên miền cần build lại. Biến `VITE_*` hiển thị trong trình duyệt, chỉ dùng cho thông tin công khai.

Nếu frontend và backend cùng origin, bỏ `VITE_API_BASE_URL` và chuyển tiếp `/api/*` và `/ws` tới backend. Với hai origin, backend phải nhận trực tiếp hai đường dẫn này. Bật HTTPS và [WebSocket Upgrade](https://docs.aws.amazon.com/elasticloadbalancing/latest/application/load-balancer-listeners.html) cho `/ws`. Cho phép request multipart ít nhất 55 MB tại proxy để ứng dụng nhận tệp tối đa 50 MB.

## 5. Kiểm tra bàn giao

- Mở `https://<backend>/api/healthcheck` và kiểm tra dòng `CloudChat is running!`. Bước này chỉ xác nhận HTTP hoạt động.
- Dùng hai trình duyệt đăng nhập, kết bạn, gửi tin có dấu và emoji, sửa và thu hồi. Xác nhận phía nhận cập nhật ngay, không cần tải lại.
- Gửi DOCX, XLSX, CSV, ZIP. Mở được tệp ở tài khoản nhận và tải lại sau khi thay container.
- Kiểm tra lịch sử và ảnh đại diện sau khi khởi động lại. Thử phục hồi bản sao lưu trước khi bỏ hệ thống cũ.
