# 简文 · 智能公文助手

一个面向中文公文起草场景的 AI 助手。通过对话描述发文需求，即可生成结构化公文，并在浏览器中实时分页预览、继续编辑和下载 DOCX。

![Java 21](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 4](https://img.shields.io/badge/Spring%20Boot-4.0-6DB33F?logo=springboot&logoColor=white)
![Vue 3](https://img.shields.io/badge/Vue-3.5-42B883?logo=vuedotjs&logoColor=white)
![Vite 7](https://img.shields.io/badge/Vite-7-646CFF?logo=vite&logoColor=white)

> 项目内置本地演示助手，不配置模型也能体验完整流程；配置 OpenAI 兼容接口后，可使用真实大模型生成内容。

## 界面预览

![生成公文并实时分页预览](docs/images/generated-document.png)

<table>
  <tr>
    <td width="50%"><img src="docs/images/overview.png" alt="初始工作台"></td>
    <td width="50%"><img src="docs/images/edit-mode.png" alt="公文编辑模式"></td>
  </tr>
  <tr>
    <td align="center">对话与预览工作台</td>
    <td align="center">可视化编辑模式</td>
  </tr>
</table>

## 功能特点

- 对话式起草：根据自然语言需求生成标题、主送机关、正文、发文单位和成文日期。
- 文种识别：自动识别公文类型，也可手动指定文种。
- 流式生成：通过 SSE 实时展示思考过程、回复和公文内容。
- A4 分页预览：按公文版式实时分页，展示页数、字数和同步状态。
- 在线编辑：支持修改标题、主送机关、正文层级、发文单位和日期。
- DOCX 导出：生成带页面、字体、字号、行距和页码设置的 Word 文档。
- 双运行模式：可直接使用本地演示助手，也可接入 OpenAI 兼容模型服务。

当前支持 18 种文种：条例、规定、办法、决定、命令、指示、批复、通知、通报、公告、通告、议案、请示、报告、调查报告、总结报告、函、会议纪要。

## 技术栈

| 模块 | 技术 |
| --- | --- |
| 前端 | Vue 3、Vite、Tiptap、Paged.js |
| 后端 | Java 21、Spring Boot 4、Maven |
| 通信 | REST API、Server-Sent Events（SSE） |
| 模型 | OpenAI 兼容的 `/chat/completions` 接口 |
| 导出 | 后端生成 Office Open XML（DOCX） |

## 快速开始

### 环境要求

- JDK 21
- Maven 3.9+
- Node.js 20.19+ 或 22.12+
- npm 10+

### 1. 启动后端

```bash
cd backend
mvn spring-boot:run
```

后端默认运行在 `http://localhost:8080`。不设置任何模型环境变量时，会自动使用本地演示助手。

### 2. 启动前端

打开另一个终端：

```bash
cd frontend
npm install
npm run dev
```

浏览器访问 `http://localhost:5173`。

### 3. 开始使用

在左侧输入需求，例如：

```text
起草一份安全生产检查通知，发文单位是星河科技有限公司，
检查时间为7月20日至7月25日，发送给各部门、各所属单位。
```

生成完成后，可在右侧切换“分页预览”和“编辑”，或点击右上角下载 DOCX。

## 接入大模型

项目支持实现 OpenAI Chat Completions 协议的模型服务。启动后端前设置以下环境变量：

| 环境变量 | 必填 | 说明 |
| --- | --- | --- |
| `AI_BASE_URL` | 是 | 模型服务地址，通常以 `/v1` 结尾 |
| `AI_MODEL` | 是 | 模型名称 |
| `AI_API_KEY` | 否 | API Key；服务不需要鉴权时可留空 |

PowerShell 示例：

```powershell
$env:AI_BASE_URL="https://your-model-service.example/v1"
$env:AI_MODEL="your-model-name"
$env:AI_API_KEY="your-api-key"
cd backend
mvn spring-boot:run
```

Bash 示例：

```bash
export AI_BASE_URL="https://your-model-service.example/v1"
export AI_MODEL="your-model-name"
export AI_API_KEY="your-api-key"
cd backend
mvn spring-boot:run
```

如果前后端不使用默认地址，可在启动前端时设置 `VITE_API_BASE_URL`：

```bash
VITE_API_BASE_URL=http://localhost:8080/api npm run dev
```

> 不要把真实 API Key 写入源码、提交到 Git，或放入公开截图。

## 项目结构

```text
.
├── backend/                    # Spring Boot 后端
│   ├── src/main/java/          # API、模型调用、演示助手、DOCX 生成
│   ├── src/main/resources/     # 应用配置
│   └── src/test/               # 后端测试
├── frontend/                   # Vue 前端
│   ├── src/App.vue             # 对话、流式状态与工作台
│   ├── src/DocumentBodyEditor.vue
│   ├── src/PaginatedDocumentPreview.vue
│   └── src/styles.css
├── docs/images/                # README 截图
└── README.md
```

## API

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/status` | 获取后端、流协议和当前助手模式 |
| `POST` | `/api/chat` | 非流式生成或修改公文 |
| `POST` | `/api/chat/stream` | 通过 SSE 流式生成或修改公文 |
| `POST` | `/api/documents/download` | 根据结构化公文生成 DOCX |

## 构建与测试

```bash
# 后端测试
cd backend
mvn test

# 前端生产构建
cd ../frontend
npm run build
```

当前测试覆盖文种识别、演示助手、公文生成、模型响应解析和 SSE 控制器等核心逻辑。

## 使用说明

- 本地演示助手用于快速体验交互和文档流程，内容为规则生成；正式使用建议接入经过评估的模型服务。
- AI 生成内容可能不准确。发布公文前，请人工核对事实、政策依据、单位名称、日期和权限范围。
- 项目不会在默认配置中保存模型地址或密钥，敏感配置应通过环境变量注入。

## 参与贡献

欢迎提交 Issue 和 Pull Request。提交改动前，请确保 `mvn test` 与 `npm run build` 均可通过。
