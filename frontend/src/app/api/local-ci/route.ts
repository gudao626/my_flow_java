import { forwardJavaApi } from "@/server/java-backend";

export async function POST(request: Request) {
  try {
    const body = await request.json() as { job_url?: unknown };
    if (typeof body.job_url !== "string" || body.job_url.length > 1000) {
      return Response.json({ detail: "请填写 Job 链接。" }, { status: 400 });
    }
    return forwardJavaApi("/api/ci/diagnoses", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ job_url: body.job_url }),
    });
  } catch { return Response.json({ detail: "请求格式无效。" }, { status: 400 }); }
}
