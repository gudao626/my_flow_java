package com.myflow.mapper;

import com.myflow.vo.WeeklyScheduleVO;

import org.apache.ibatis.annotations.*;

import java.util.List;

public interface WeeklyScheduleMapper {
    // 主键(repo_url,week_start)原子抢占；同一周的重复调度不再次调用模型。
    @Insert(
            "INSERT IGNORE INTO weekly_report_schedule(repo_url,week_start,status,started_at)"
                + " VALUES(#{repoUrl},#{weekStart},'started',#{startedAt})")
    int claim(
            @Param("repoUrl") String repoUrl,
            @Param("weekStart") String weekStart,
            @Param("startedAt") String startedAt);

    @Update(
            "UPDATE weekly_report_schedule SET"
                + " status=#{status},finished_at=#{finishedAt},report_id=#{reportId} WHERE"
                + " repo_url=#{repoUrl} AND week_start=#{weekStart} AND status='started'")
    int finish(
            @Param("repoUrl") String repoUrl,
            @Param("weekStart") String weekStart,
            @Param("status") String status,
            @Param("finishedAt") String finishedAt,
            @Param("reportId") String reportId);

    @Select(
            "SELECT repo_url AS repoUrl,week_start AS weekStart,status,started_at AS"
                + " startedAt,finished_at AS finishedAt,report_id AS reportId FROM"
                + " weekly_report_schedule ORDER BY started_at DESC LIMIT 20")
    List<WeeklyScheduleVO.Run> recent();
}
