import { forwardJavaApi } from "@/server/java-backend";

export async function GET(request: Request) {
  const query = new URL(request.url).searchParams;
  const repo = query.get("repo_url") ?? "";
  const path = query.get("path") ?? "";
  const sha = query.get("commit_sha") ?? "";
  const mode = query.get("mode") ?? "entries";
  if (!/^https:\/\/github\.com\/[A-Za-z0-9-]+\/[A-Za-z0-9_.-]+\/?$/i.test(repo)
      || path.length > 400 || sha.length > 40 || !["entries", "file"].includes(mode))
    return Response.json({ detail: "仓库、路径或读取方式无效。" }, { status: 400 });
  if (mode === "file" && !/^[0-9a-f]{40}$/i.test(sha))
    return Response.json({ detail: "读取文件需要先获取提交 SHA。" }, { status: 400 });
  const params = new URLSearchParams({ repo_url: repo, path, commit_sha: sha });
  if (mode === "file") {
    const start = query.get("start_line") ?? "1";
    if (!/^[1-9][0-9]{0,5}$/.test(start))
      return Response.json({ detail: "起始行号无效。" }, { status: 400 });
    params.set("start_line", start);
  }
  return forwardJavaApi(`/api/repo-code/${mode}?${params}`);
}
