# 在线考试系统 API 文档

> 基础路径 `/api`，Swagger UI: http://localhost:8080/swagger-ui.html

## 一、认证

### 1. 登录
- `POST /api/auth/login`
- Content-Type: `application/x-www-form-urlencoded`
- 参数: `username`, `password`
- 返回:
```json
{ "id": 1, "username": "student1", "realName": "李小明", "name": "李小明", "role": "STUDENT", "className": "软件1班" }