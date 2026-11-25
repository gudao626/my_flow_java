import { redirect } from "next/navigation";

// Java 版本直接进入已接通的工作台，不把用户导向旧 LangGraph SDK 聊天入口。
export default function Home() {
  redirect("/agent-lab");
}
