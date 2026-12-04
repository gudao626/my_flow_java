import { forwardJavaApi } from "@/server/java-backend";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  if (query.get("action") === "schedule") return forwardJavaApi("/api/weekly-reports/schedule");
  const id = query.get("report_id");
  if (id !== null) {
    if (!uuid.test(id)) return Response.json({ detail: "周报编号无效。" }, { status: 400 });
    return forwardJavaApi(`/api/weekly-reports/${id}`);
  }
  const limit = query.get("limit") ?? "5", offset = query.get("offset") ?? "0";
  if (!/^\d+$/.test(limit) || !/^\d+$/.test(offset)) return Response.json({ detail: "分页参数无效。" }, { status: 400 });
  return forwardJavaApi(`/api/weekly-reports?limit=${limit}&offset=${offset}`);
}

export async function POST(request: Request) {
  const query = new URL(request.url).searchParams;
  if (query.get("action") === "trigger") {
    const key = request.headers.get("X-Action-Approval-Key") ?? "";
    if (!key || key.length > 500) return Response.json({ detail: "请输入人工确认密钥。" }, { status: 400 });
    return forwardJavaApi("/api/weekly-reports/schedule/trigger", { method: "POST", headers: { "X-Action-Approval-Key": key } });
  }
  if (query.get("action") === "publish") {
    const id = query.get("report_id") ?? "";
    if (!uuid.test(id)) return Response.json({ detail: "周报编号无效。" }, { status: 400 });
    const key = request.headers.get("X-Action-Approval-Key") ?? "";
    if (!key || key.length > 500) return Response.json({ detail: "请输入人工确认密钥。" }, { status: 400 });
    return forwardJavaApi(`/api/weekly-reports/${id}/publish`, { method: "POST", headers: { "X-Action-Approval-Key": key } });
  }
  let body: unknown;
  try { body = await request.json(); } catch { return Response.json({ detail: "请求 JSON 无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("repo_url" in body) || !("week_start" in body)
      || typeof body.repo_url !== "string" || typeof body.week_start !== "string"
      || body.repo_url.length > 300 || body.week_start.length > 10)
    return Response.json({ detail: "请填写仓库主页和周一日期。" }, { status: 400 });
  return forwardJavaApi("/api/weekly-reports", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
}
