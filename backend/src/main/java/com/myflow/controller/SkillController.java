package com.myflow.controller;

import com.myflow.dto.Result;
import com.myflow.dto.SkillRunRequestDTO;
import com.myflow.runtime.SkillRuntimeService;
import com.myflow.vo.SkillDescriptorVO;
import com.myflow.vo.SkillRunVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Skill Runtime 接口：技能是后端白名单策略，不是模型临时拼出的任意工具集合。 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/skills")
public class SkillController {
    private final SkillRuntimeService runtime;

    @GetMapping
    public Result<List<SkillDescriptorVO>> list() {
        return Result.ok(runtime.listSkills());
    }

    @PostMapping("/{name}/run")
    public Result<SkillRunVO> run(@PathVariable String name, @Valid @RequestBody SkillRunRequestDTO request) {
        return Result.ok(runtime.run(name, request));
    }
}
