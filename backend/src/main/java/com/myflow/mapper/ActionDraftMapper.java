package com.myflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.myflow.entity.ActionDraft;

import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface ActionDraftMapper extends BaseMapper<ActionDraft> {
    @Update(
            "UPDATE action_drafts SET status='executing',updated_at=#{now} WHERE id=#{id} AND"
                + " status='pending'")
    int claim(@Param("id") String id, @Param("now") String now);

    @Update(
            "UPDATE action_drafts SET status=#{status},comment_url=#{commentUrl},updated_at=#{now}"
                + " WHERE id=#{id} AND status='executing'")
    int finish(
            @Param("id") String id,
            @Param("status") String status,
            @Param("commentUrl") String commentUrl,
            @Param("now") String now);

    @Update(
            "UPDATE action_drafts SET status='cancelled',updated_at=#{now} WHERE id=#{id} AND"
                + " status='pending'")
    int cancel(@Param("id") String id, @Param("now") String now);

    @Select(
            "SELECT id,issue_url,body,status,created_at,updated_at,comment_url FROM action_drafts"
                + " ORDER BY rowid DESC LIMIT #{limit} OFFSET #{offset}")
    List<ActionDraft> selectHistory(@Param("limit") int limit, @Param("offset") int offset);
}
