import { forwardJavaApi } from "@/server/java-backend";

// 页面始终通过固定接口访问 Java，不能由浏览器指定任意目标主机。
export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("review_id");
  if (id && !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id)) {
    return Response.json({ detail: "报告 ID 无效。" }, { status: 400 });
  }
  const params = new URLSearchParams({ limit: query.get("limit") ?? "5", offset: query.get("offset") ?? "0" });
  return forwardJavaApi(`/api/reviews${id ? `/${id}` : `?${params}`}`);
}

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); }
  catch { return Response.json({ detail: "请求不是有效 JSON。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("pr_url" in body) || typeof body.pr_url !== "string") {
    return Response.json({ detail: "请填写 PR 链接。" }, { status: 400 });
  }
  return forwardJavaApi("/api/reviews", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ pr_url: body.pr_url }),
  });
}
