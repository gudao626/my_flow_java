/** Java 对外使用 Result<T>；代理统一拆出 data，页面继续使用原有业务对象。 */
export async function forwardJavaApi(path: string, init?: RequestInit): Promise<Response> {
  const backend = process.env.AGENT_BACKEND_URL ?? "http://127.0.0.1:8001";
  try {
    const response = await fetch(`${backend.replace(/\/$/, "")}${path}`, {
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
