package com.ruoyi.crm.dto;

import java.math.BigDecimal;
import java.util.Date;

import com.ruoyi.common.annotation.Excel;

import lombok.Getter;
import lombok.Setter;

/**
 * 网关原始流水上传导入对象
 *
 * <p>只用于手工上传的 Excel 解析，不落库：解析后由
 * {@code IGatewayCallLogService#uploadAndIngest} 生成流水号、补齐客户与模型编码，再走与网关
 * 上报相同的入库逻辑。</p>
 *
 * <p><b>文件中不含流水号</b>：流水号由上传接口按行内容派生
 * （{@code UP-yyyyMMddHHmmss-内容摘要}），同一行内容在任意文件里都得到同一个流水号，
 * 从而保留 {@code uk_call_no} 的幂等能力，重复上传不会重复计费。</p>
 *
 * <p>客户不在文件里，由上传弹窗指定（一次上传归属一个客户，避免多客户混表时误归属）；
 * 模型只填「模型标识」：命中 {@code crm_gateway_pull_map} 的 PRODUCT 规则时解析为映射后的
 * {@code product_code}，未命中则直接以模型标识作为 {@code product_code}，
 * 因此该列也可以直接填系统内的模型编码。文件里的「模型变体」列已取消，多档模型请通过
 * 模型映射规则区分。</p>
 *
 * <p>列顺序无关，按表头名匹配，多余列会被忽略。</p>
 *
 * @author ruoyi
 * @date 2026-11-15
 */
@Getter
@Setter
public class GatewayCallLogUploadDto
{
    /**
     * 上游模型标识，按 PRODUCT 映射解析模型编码
     *
     * <p>模板取消「模型编码」「模型变体」列后，本列是模型归属的唯一入口：
     * 未命中映射规则时直接作为 {@code product_code} 使用。</p>
     */
    @Excel(name = "模型标识", sort = 1, width = 24,
            prompt = "必填。上游模型标识；也可直接填系统内的模型编码")
    private String modelKey;

    /** 模型类型 LLM/Embedding/TTS/Image */
    @Excel(name = "模型类型", sort = 2, width = 12)
    private String modelType;

    /** 输入token */
    @Excel(name = "输入token", sort = 3, width = 14)
    private Long promptTokens;

    /** 输出token */
    @Excel(name = "输出token", sort = 4, width = 14)
    private Long completionTokens;

    /** 总token，留空时按输入+输出汇总 */
    @Excel(name = "总token", sort = 5, width = 14)
    private Long totalTokens;

    /** 刊例价费用 */
    @Excel(name = "刊例价费用", sort = 6, width = 18, scale = 8)
    private BigDecimal totalFees;

    /** 折后费用（渠道实际扣费口径） */
    @Excel(name = "折后费用", sort = 7, width = 18, scale = 8)
    private BigDecimal actualFees;

    /** 调用时间，计费归属时间 */
    @Excel(name = "调用时间", sort = 8, width = 20, dateFormat = "yyyy-MM-dd HH:mm:ss",
            prompt = "必填。支持 yyyy-MM-dd HH:mm:ss / yyyy/MM/dd HH:mm:ss")
    private Date callTime;

    /**
     * 调用状态
     *
     * <p>用字符串接收而不是整数：导入时 Excel 里既可能填「成功/失败」，也可能填 1/0，
     * 由服务层统一归一，避免 {@code @Excel(readConverterExp)} 对纯数字不做反查导致丢值。</p>
     */
    @Excel(name = "调用状态", sort = 9, width = 12, prompt = "选填。成功/失败 或 1/0，留空按成功处理")
    private String callStatusText;

    /** 失败原因 */
    @Excel(name = "失败原因", sort = 10, width = 30)
    private String errMsg;
}
