import { forwardJavaApi } from "@/server/java-backend";

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("snapshot_id");
  if (id !== null) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id))
      return Response.json({ detail: "快照编号无效。" }, { status: 400 });
    return forwardJavaApi(`/api/repo-health/${id}`);
  }
  const params = new URLSearchParams({limit: query.get("limit") ?? "5", offset: query.get("offset") ?? "0"});
  return forwardJavaApi(`/api/repo-health?${params}`);
}

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); } catch { return Response.json({ detail: "请求 JSON 无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("repo_url" in body)
      || typeof body.repo_url !== "string" || body.repo_url.length > 1000)
    return Response.json({ detail: "请填写 GitHub 仓库主页链接。" }, { status: 400 });
  return forwardJavaApi("/api/repo-health", {method:"POST", headers:{"Content-Type":"application/json"}, body: JSON.stringify({repo_url:body.repo_url.trim()})});
}
