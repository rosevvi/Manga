package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

import static com.manga.common.constant.ValidationConstants.SHOT_VIDEO_PROMPT_MAX_LENGTH;

/** 为当前项目镜头创建视频提案，交由现有审批和生成流程执行。 */
@Component
public class ProposeVideoGenerationCapability extends AbstractChangeSetCapability {
    /** 只接收用户可选参数，模型及连接信息由服务端的视频配置解析。 */
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"properties":{
              "shotId":{"type":"integer","minimum":1},
              "configId":{"type":["integer","null"],"minimum":1},
              "prompt":{"type":"string","minLength":1,"maxLength":%d},
              "seconds":{"type":"integer","minimum":4,"maximum":12},
              "aspectRatio":{"type":"string","enum":["16:9","9:16","1:1","4:3","3:4","21:9"]}
            },"required":["shotId","prompt","seconds","aspectRatio"]}
            """.formatted(SHOT_VIDEO_PROMPT_MAX_LENGTH);

    /** 视频提案沿用项目归属、镜头校验和审批策略。 */
    public ProposeVideoGenerationCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.VIDEO_GENERATION, CapabilityName.PROPOSE_VIDEO_GENERATION,
                "为当前项目的一个分镜镜头提交视频生成提案。指定配置时须使用当前用户实际拥有的视频配置 ID；省略时使用用户默认视频配置。审批通过后由平台发起生成作业。",
                SCHEMA);
    }
}
