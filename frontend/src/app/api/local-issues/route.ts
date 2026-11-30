import { forwardJavaApi } from "@/server/java-backend";

// 只转发固定的 Java 接口；浏览器不能指定后端主机。
export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("triage_id");
  if (id !== null) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id)) {
      return Response.json({ detail: "分诊编号无效。" }, { status: 400 });
    }
    return forwardJavaApi(`/api/issues/triages/${id}`);
  }
  const params = new URLSearchParams({ limit: query.get("limit") ?? "5", offset: query.get("offset") ?? "0" });
  if (query.has("issue_url")) params.set("issue_url", query.get("issue_url")!);
  return forwardJavaApi(`/api/issues/triages?${params}`);
}

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); }
  catch { return Response.json({ detail: "请求不是有效 JSON。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("issue_url" in body)
      || typeof body.issue_url !== "string" || !body.issue_url.trim() || body.issue_url.length > 1000) {
    return Response.json({ detail: "请填写 Issue 链接。" }, { status: 400 });
  }
  return forwardJavaApi("/api/issues/triages", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ issue_url: body.issue_url }),
  });
}
