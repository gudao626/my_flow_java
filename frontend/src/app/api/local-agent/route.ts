import { forwardJavaApi as forward } from "@/server/java-backend";

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("trace_id");
  if (id) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id)) {
      return Response.json({ detail: "执行 ID 格式错误。" }, { status: 400 });
    }
    return forward(`/api/executions/${id}`);
  }
  const params = new URLSearchParams();
  for (const key of ["limit", "offset", "finish_reason"]) {
    const value = query.get(key);
    if (value) params.set(key, value);
  }
  return forward(`/api/executions?${params}`);
}

export async function POST(request: Request) {
  try {
    const body = await request.json() as { message?: unknown };
    if (typeof body.message !== "string" || !body.message.trim() || body.message.length > 8000) {
      return Response.json({ detail: "请输入 1 到 8000 个字符。" }, { status: 400 });
    }
    // 本页先使用无会话聊天：每次发送是独立任务，不隐式附加旧聊天。
    return forward("/api/chat", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message: body.message }),
    });
  } catch {
    return Response.json({ detail: "请求正文不是有效 JSON。" }, { status: 400 });
  }
}
