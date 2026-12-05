import { forwardJavaApi } from "@/server/java-backend";

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("document_id");
  if (id !== null) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id))
      return Response.json({ detail: "文档编号无效。" }, { status: 400 });
    return forwardJavaApi(`/api/knowledge/documents/${id}`);
  }
  if (query.get("action") === "search") {
    const params = new URLSearchParams({ q: query.get("q") ?? "", limit: query.get("limit") ?? "5",
      repo_url: query.get("repo_url") ?? "" });
    return forwardJavaApi(`/api/knowledge/search?${params}`);
  }
  const params = new URLSearchParams({ limit: query.get("limit") ?? "5", offset: query.get("offset") ?? "0" });
  return forwardJavaApi(`/api/knowledge/documents?${params}`);
}

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); }
  catch { return Response.json({ detail: "请求不是有效 JSON。" }, { status: 400 }); }
  if (new URL(request.url).searchParams.get("action") === "activate") {
    if (!body || typeof body !== "object" || !("document_id" in body)
        || typeof body.document_id !== "string"
        || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(body.document_id))
      return Response.json({ detail: "文档编号无效。" }, { status: 400 });
    // 来源由 Java 根据文档 ID 查出，不能让浏览器指定另一个来源。
    return forwardJavaApi(`/api/knowledge/documents/${body.document_id}/activate`, { method: "POST" });
  }
  if (!body || typeof body !== "object" || !("title" in body) || !("source_ref" in body) || !("content" in body)
      || typeof body.title !== "string" || !body.title.trim() || body.title.length > 200
      || typeof body.source_ref !== "string" || !body.source_ref.trim() || body.source_ref.length > 300
      || typeof body.content !== "string" || !body.content.trim() || body.content.length > 60000
      || ("repo_url" in body && (typeof body.repo_url !== "string" || body.repo_url.length > 300)))
    return Response.json({ detail: "请填写标题、来源和正文，正文最多 60000 字符。" }, { status: 400 });
  return forwardJavaApi("/api/knowledge/documents", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ title: body.title, repo_url: "repo_url" in body ? body.repo_url : "",
      source_ref: body.source_ref, content: body.content }),
  });
}
