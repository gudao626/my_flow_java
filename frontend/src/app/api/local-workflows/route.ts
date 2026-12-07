import { forwardJavaApi } from "@/server/java-backend";
export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  if (query.get("action") === "ci-jobs") {
    const prUrl = query.get("pr_url")?.trim() ?? "";
    if (!prUrl || prUrl.length > 1000)
      return Response.json({ detail: "请先填写 GitHub PR 链接。" }, { status: 400 });
    return forwardJavaApi(`/api/workflows/ci-jobs?pr_url=${encodeURIComponent(prUrl)}`);
  }
  if (query.get("action") === "metrics") {
    return forwardJavaApi("/api/workflows/metrics");
  }
  const id = query.get("run_id");
  if (id !== null) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id))
      return Response.json({ detail: "工作流编号无效。" }, { status: 400 });
    // 评估只读取已保存报告，不会重新运行模型或 GitHub 查询。
    if (query.get("action") === "evaluation")
      return forwardJavaApi(`/api/workflows/${id}/evaluation`);
    return forwardJavaApi(`/api/workflows/${id}`);
  }
  const params = new URLSearchParams({ limit: query.get("limit") ?? "5", offset: query.get("offset") ?? "0" });
  return forwardJavaApi(`/api/workflows?${params}`);
}
export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); } catch { return Response.json({ detail: "请求 JSON 无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("pr_url" in body) || !("job_url" in body)
      || typeof body.pr_url !== "string" || !body.pr_url.trim() || body.pr_url.length > 1000
      || typeof body.job_url !== "string" || !body.job_url.trim() || body.job_url.length > 1000
      || ("issue_url" in body && (typeof body.issue_url !== "string" || body.issue_url.length > 1000)))
    return Response.json({ detail: "请填写 PR 和具体 Job 链接。" }, { status: 400 });
  const issueUrl = "issue_url" in body && typeof body.issue_url === "string" ? body.issue_url.trim() : "";
  return forwardJavaApi("/api/workflows", { method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ pr_url: body.pr_url, job_url: body.job_url, ...(issueUrl ? { issue_url: issueUrl } : {}) }) });
}
