import {forwardJavaApi} from "@/server/java-backend";
const idPattern=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export async function GET(request:Request){const q=new URL(request.url).searchParams;
  if(q.get("action")==="search"){
    const repo=q.get("repo_url")??"",term=q.get("q")??"";
    if(!repo||repo.length>1000||!term||term.length>200)return Response.json({detail:"请填写仓库链接与检索词。"},{status:400});
    return forwardJavaApi(`/api/project-memories/search?repo_url=${encodeURIComponent(repo)}&q=${encodeURIComponent(term)}&limit=5`);
  }
  const id=q.get("id");if(id!==null){if(!idPattern.test(id))return Response.json({detail:"记忆编号无效。"},{status:400});return forwardJavaApi(`/api/project-memories/${id}`);}
  const params=new URLSearchParams({limit:q.get("limit")??"10",offset:q.get("offset")??"0"});
  return forwardJavaApi(`/api/project-memories?${params}`);
}
export async function POST(request:Request){const q=new URL(request.url).searchParams;const action=q.get("action");
  if(action){const id=q.get("id")??"";if(!idPattern.test(id)||!["approve","revoke"].includes(action))return Response.json({detail:"操作或编号无效。"},{status:400});
    const key=request.headers.get("X-Action-Approval-Key")??"";if(!key)return Response.json({detail:"请输入审批密钥。"},{status:400});
    return forwardJavaApi(`/api/project-memories/${id}/${action}`,{method:"POST",headers:{"X-Action-Approval-Key":key}});
  }
  let body:unknown;try{body=await request.json();}catch{return Response.json({detail:"请求 JSON 无效。"},{status:400});}
  if(!body||typeof body!=="object"||!("repo_url" in body)||!("content" in body)||!("source_ref" in body)
    ||typeof body.repo_url!=="string"||typeof body.content!=="string"||typeof body.source_ref!=="string"
    ||body.repo_url.length>1000||body.content.length>2000||body.source_ref.length>1000)
    return Response.json({detail:"请填写仓库、记忆内容和来源。"},{status:400});
  return forwardJavaApi("/api/project-memories",{method:"POST",headers:{"Content-Type":"application/json"},
    body:JSON.stringify({repo_url:body.repo_url.trim(),content:body.content.trim(),source_ref:body.source_ref.trim()})});
}
