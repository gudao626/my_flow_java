import { forwardJavaApi } from "@/server/java-backend";
const idPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export async function GET(request: Request) {
  const q = new URL(request.url).searchParams;
  const id = q.get("id");
  if(id !== null) {
    if(!idPattern.test(id)) return Response.json({detail:"草稿编号无效。"},{status:400});
    return forwardJavaApi(`/api/action-drafts/${id}`);
  }
  const params = new URLSearchParams({limit:q.get("limit")??"10",offset:q.get("offset")??"0"});
  return forwardJavaApi(`/api/action-drafts?${params}`);
}

export async function POST(request: Request) {
  const q = new URL(request.url).searchParams;
  const action = q.get("action");
  if(action) {
    const id = q.get("id")??"";
    if(!idPattern.test(id) || !["confirm","cancel"].includes(action))
      return Response.json({detail:"操作或草稿编号无效。"},{status:400});
    if(action === "cancel") return forwardJavaApi(`/api/action-drafts/${id}/cancel`,{method:"POST"});
    const key = request.headers.get("X-Action-Approval-Key")??"";
    if(!key) return Response.json({detail:"请输入人工确认密钥。"},{status:400});
    return forwardJavaApi(`/api/action-drafts/${id}/confirm`,{method:"POST",headers:{"X-Action-Approval-Key":key}});
  }
  let body:unknown;
  try{body=await request.json();}catch{return Response.json({detail:"请求 JSON 无效。"},{status:400});}
  if(!body || typeof body!=="object" || !("issue_url" in body) || !("body" in body)
    || typeof body.issue_url!=="string" || typeof body.body!=="string"
    || body.issue_url.length>1000 || body.body.length>5000)
    return Response.json({detail:"请填写 Issue 链接和 1～5000 字评论。"},{status:400});
  return forwardJavaApi("/api/action-drafts",{method:"POST",headers:{"Content-Type":"application/json"},
    body:JSON.stringify({issue_url:body.issue_url.trim(),body:body.body.trim()})});
}
