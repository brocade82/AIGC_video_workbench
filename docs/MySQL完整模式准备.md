# MySQL 完整模式准备

## 已初始化内容

本机已完成以下数据库准备：

```text
数据库：travel_video
账号：travel_video
密码：travel_video_2026
地址：127.0.0.1:3306
```

`stage34_media_backend/src/main/resources/application.yml` 已切换为该账号。

MySQL 完整模式启动时，Hibernate 会自动创建并维护以下表：

```text
projects
jobs
storyboards
assets
compliance_records
```

## 手动重建命令

如果换到新机器，先登录 MySQL root：

```powershell
mysql -h127.0.0.1 -uroot -p
```

然后执行：

```sql
CREATE DATABASE IF NOT EXISTS travel_video
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_unicode_ci;

CREATE USER IF NOT EXISTS 'travel_video'@'localhost'
  IDENTIFIED BY 'travel_video_2026';

CREATE USER IF NOT EXISTS 'travel_video'@'127.0.0.1'
  IDENTIFIED BY 'travel_video_2026';

GRANT ALL PRIVILEGES ON travel_video.* TO 'travel_video'@'localhost';
GRANT ALL PRIVILEGES ON travel_video.* TO 'travel_video'@'127.0.0.1';
FLUSH PRIVILEGES;
```

## 启动完整模式

不设置 `demo` profile：

```text
java -jar target/travel-video-backend-0.0.1-SNAPSHOT.jar
```

IDEA 中不要勾选 Active profiles 为 `demo`，直接运行 `TravelVideoBackendApplication`。

## 验证

```powershell
mysql -h127.0.0.1 -utravel_video -ptravel_video_2026 travel_video -e "SHOW TABLES;"
```
