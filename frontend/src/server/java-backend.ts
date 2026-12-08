/** Java 对外使用 Result<T>；代理统一拆出 data，页面继续使用原有业务对象。 */
export async function forwardJavaApi(path: string, init?: RequestInit): Promise<Response> {
  const backend = javaBackendUrl(path);
  try {
    const response = await fetch(backend, {
      ...init,
      cache: "no-store",
    });
    const result = await response.json() as {
      success?: boolean;
      errorMsg?: string;
      data?: unknown;
    };
    if (!response.ok || result.success !== true) {
      return Response.json(
        { detail: result.errorMsg ?? "Java 后端返回了异常结果。" },
        { status: response.ok ? 502 : response.status },
      );
    }
    return Response.json(result.data, { status: response.status });
  } catch {
    return Response.json({ detail: "无法连接 Java 后端或响应格式无效，请检查后端服务。" }, { status: 502 });
  }
}

/** 返回 Java 后端地址；SSE 不能先 json()，因此由专用代理直接转发流。 */
export function javaBackendUrl(path: string): string {
  const backend = process.env.AGENT_BACKEND_URL ?? "http://127.0.0.1:8001";
  return `${backend.replace(/\/$/, "")}${path}`;
}

export async function streamJavaApi(path: string, init?: RequestInit): Promise<Response> {
  try {
    const response = await fetch(javaBackendUrl(path), { ...init, cache: "no-store" });
    if (!response.ok || !response.body) {
      let detail = `Java 后端返回了异常结果 (${response.status})。`;
      try {
        const payload = await response.json() as { errorMsg?: string; detail?: string };
        detail = payload.errorMsg ?? payload.detail ?? detail;
      } catch { /* 保留状态码信息 */ }
      return Response.json({ detail }, { status: response.status || 502 });
    }
    return new Response(response.body, {
      status: response.status,
      headers: {
        "Content-Type": "text/event-stream; charset=utf-8",
        "Cache-Control": "no-cache, no-transform",
        Connection: "keep-alive",
        "X-Accel-Buffering": "no",
      },
    });
  } catch {
    return Response.json({ detail: "无法连接 Java 后端，请检查后端服务。" }, { status: 502 });
  }
}
