import { forwardJavaApi, streamJavaApi } from "@/server/java-backend";

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); } catch { return Response.json({ detail: "请求 JSON 无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("kind" in body) || typeof body.kind !== "string")
    return Response.json({ detail: "kind 必须是 chat 或 workflow。" }, { status: 400 });
  if (body.kind === "chat") {
    if (!("message" in body) || typeof body.message !== "string" || !body.message.trim() || body.message.length > 8000)
      return Response.json({ detail: "请填写 1-8000 字符的任务描述。" }, { status: 400 });
    const sessionId = "session_id" in body && typeof body.session_id === "string" ? body.session_id : undefined;
    return forwardJavaApi("/api/agent-runs/chat", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ message: body.message, ...(sessionId ? { session_id: sessionId } : {}) }) });
  }
  if (body.kind === "workflow") {
    if (!("pr_url" in body) || !("job_url" in body) || typeof body.pr_url !== "string" || typeof body.job_url !== "string"
        || !body.pr_url.trim() || !body.job_url.trim() || body.pr_url.length > 1000 || body.job_url.length > 1000)
      return Response.json({ detail: "请填写 PR 链接和具体 CI Job 链接。" }, { status: 400 });
    const issueUrl = "issue_url" in body && typeof body.issue_url === "string" ? body.issue_url.trim() : "";
    return forwardJavaApi("/api/agent-runs/workflow", { method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ pr_url: body.pr_url.trim(), job_url: body.job_url.trim(), ...(issueUrl ? { issue_url: issueUrl } : {}) }) });
  }
  return Response.json({ detail: "kind 必须是 chat 或 workflow。" }, { status: 400 });
}

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("run_id") ?? "";
  if (!uuid.test(id)) return Response.json({ detail: "AgentRun 编号无效。" }, { status: 400 });
  if (query.get("action") === "events") {
    const after = query.get("after_seq") ?? "0";
    if (!/^\d+$/.test(after)) return Response.json({ detail: "事件游标无效。" }, { status: 400 });
    return streamJavaApi(`/api/agent-runs/${id}/events?after_seq=${after}`, { headers: { Accept: "text/event-stream" } });
  }
  return forwardJavaApi(`/api/agent-runs/${id}`);
}
