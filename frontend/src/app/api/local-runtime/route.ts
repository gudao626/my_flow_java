import { forwardJavaApi } from "@/server/java-backend";

export async function GET(request: Request) {
  const action = new URL(request.url).searchParams.get("action") ?? "tools";
  if (action === "skills") return forwardJavaApi("/api/skills");
  if (action === "tools") return forwardJavaApi("/api/mcp/tools");
  return Response.json({ detail: "运行时查询类型无效。" }, { status: 400 });
}

export async function POST(request: Request) {
  let body: unknown;
  try { body = await request.json(); } catch { return Response.json({ detail: "请求 JSON 无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("action" in body) || typeof body.action !== "string")
    return Response.json({ detail: "action 必须是 mcp_call 或 skill_run。" }, { status: 400 });
  const payload = body as Record<string, unknown>;
  if (payload.action === "mcp_call") {
    if (typeof payload.name !== "string" || !payload.arguments || typeof payload.arguments !== "object")
      return Response.json({ detail: "请填写工具名和 JSON arguments。" }, { status: 400 });
    return forwardJavaApi("/api/mcp/tools/call", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name: payload.name, arguments: payload.arguments, ...(typeof payload.repo_url === "string" ? { repo_url: payload.repo_url } : {}) }),
    });
  }
  if (payload.action === "skill_run") {
    if (typeof payload.skill_name !== "string" || !Array.isArray(payload.calls) || payload.calls.length === 0)
      return Response.json({ detail: "请填写 Skill 名称和 calls 数组。" }, { status: 400 });
    return forwardJavaApi("/api/skills/" + encodeURIComponent(payload.skill_name) + "/run", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ calls: payload.calls, parallel: payload.parallel !== false, ...(typeof payload.repo_url === "string" ? { repo_url: payload.repo_url } : {}) }),
    });
  }
  return Response.json({ detail: "action 必须是 mcp_call 或 skill_run。" }, { status: 400 });
}
