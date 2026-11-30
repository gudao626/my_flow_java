import { forwardJavaApi } from "@/server/java-backend";

// 历史和详情都是只读请求，不能转成 POST 重新生成诊断。
export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const id = query.get("diagnosis_id");
  if (id !== null) {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id)) {
      return Response.json({ detail: "诊断 ID 无效。" }, { status: 400 });
    }
    return forwardJavaApi(`/api/ci/diagnoses/${id}`);
  }
  const params = new URLSearchParams({
    limit: query.get("limit") ?? "5",
    offset: query.get("offset") ?? "0",
  });
  if (query.has("job_url")) params.set("job_url", query.get("job_url")!);
  return forwardJavaApi(`/api/ci/diagnoses?${params}`);
}

export async function POST(request: Request) {
  let body: unknown;
  try {
    body = await request.json();
  } catch { return Response.json({ detail: "请求格式无效。" }, { status: 400 }); }
  if (!body || typeof body !== "object" || !("job_url" in body)
      || typeof body.job_url !== "string" || !body.job_url.trim() || body.job_url.length > 1000) {
    return Response.json({ detail: "请填写 Job 链接。" }, { status: 400 });
  }
  return forwardJavaApi("/api/ci/diagnoses", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ job_url: body.job_url }),
  });
}
