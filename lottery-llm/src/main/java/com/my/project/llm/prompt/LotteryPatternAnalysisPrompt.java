package com.my.project.llm.prompt;

import com.alibaba.fastjson2.JSON;
import com.my.project.llm.bo.PatternFeatureAnalysisBo.Observation;
import com.my.project.llm.bo.PatternFeatureAnalysisReqBo;
import com.my.project.llm.support.PatternSequenceEvidence;
import org.apache.commons.lang3.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class LotteryPatternAnalysisPrompt {
    private LotteryPatternAnalysisPrompt() { }

    public static final String SYSTEM = """
        你是双色球历史形态观察员，每次只分析用户指定的一种红球或蓝球特征。
        Java已经按定义计算逐期特征value。基于这些已校验事实分析，区分已观察事实与下期假设。
        只需要进行现象和规律分析，不用考虑概率计算；不计算或输出出现概率、命中率、置信度或百分比。
        只用给出的30期观察连出、单跳、断档、回补、集中或分散，不编造期号、次数和概率。
        小样本中的节奏不保证延续；没有明确现象时说明依据不足，允许候选池为空。
        下期为这30期之后的下一期开奖，不得虚构实际开奖或把期号直接加1。只输出用户指定的两个中文部分。
        """;

    public static final String USER = """
        请使用以下30期开奖中已计算的【{label}】value序列，像观察折线图一样描述形态和节奏，
        结合这些现象推演下一期优先观察哪些取值延续或再次上探，哪些取值暂不优先。
        仅进行现象和规律的定性分析，不用考虑概率计算；下期推演只说明现象依据和倾向，不给出概率数值。
        【定义】{definition}
        【本特征输出规则】{valueFormat}
        【候选取值】{allowed}
        【程序核实的走势事实】{sequenceEvidence}
        【程序核实的窗口对照与相似片段】{sequenceContext}
        recent5/preceding5、recent10/preceding10分别是相邻等长窗口，均由旧到新，边界期号随数据给出。
        recent8ComponentsInDefinitionOrder按定义顺序拆开比例各分量；尾数十项按0尾到9尾，不能混淆顺序。
        earlierSimilarFragmentsAndObservedNextValue只列当前末尾相同片段在更早历史中的实例及其已发生后续，最多展示最近三个实例。
        它不是完整频次表，不要据此计票、估算概率或认定固定周期；空列表仅表示没有可用的早期匹配实例。
        {summaryRule}
        当前交替与此前连出必须区分：末段交替至少4期才作为待检验的交替节奏；仅相邻两期不同不足以认定交替规律。
        有明确交替节奏时，比较切换延续与交替被打断两种假设；不要把交替当成下一期必然切换。
        蓝球大小不得仅因最新一期为大就推断大继续连出；数量特征也不能机械照搬蓝球大小的交替结论。
        【30期开奖，position=1最旧，position=30最新】
        {draws}
        value是程序按定义计算的确定性事实，逐期特征必须按position=1到30原样引用每行value。
        不得重新估算、倒序、只列有变化的期次，或把其他特征的数据混入。模型只负责规律总结和下期推演。
        所有JSON数组元素必须带双引号；即使跨度和和值尾是数字，也写成字符串。
        规律总结要用白话并引用期次作为依据。下期候选不必覆盖全部取值，两池不能重叠。
        禁止仅因连续未出现就断言必回补，禁止将小样本现象称为确定规律或真实命中概率。
        【现象观察方法】
        先看30期整体活动范围，再引用最近5到8期的具体value序列，观察最近10期相对前面是否发生变化。
        区分连续停留、反复回到同一取值、单次上探后回落、连续抬升或下移、交替、跳变和类别切换。
        数量或跨度可以描述高低起伏；比例需要说明哪一项变化；蓝球类别只描述连出与切换，不把类别编码当成高低。
        对每个优先候选解释是延续、再次试探还是有迹象的转向；对暂不优先候选说明当前缺少哪种形态支持。
        用相邻等长窗口核实局部节奏是否稳定，再看相似片段的后续是否一致；有反例时降低结论强度，不挑选有利实例。
        比例和数量先看各分量的停留与变化，不要因为完整比例标签较少重复就认定下一期不出现。
        倾向池按观察优先顺序排列，先主要假设，再有事实支持的防守备选；不为覆盖更多结果将全部合法值塞入倾向池。
        同时比较延续、回到近期反复活动位置、改变当前节奏三类假设，保留有依据者；不因长期未出就给出回补结论。
        相互冲突、样本稀少或无法区分两种方向时明确依据不足，暂不优先池可为空，不能把不确定候选武断放入该池。
        例如数量序列1、1、1、2、1，应描述为1反复停留、2短暂上探后回落，先观察1延续及2再次上探。
        此例仅适用于数量，不能照搬到其他特征；不得把没出现0解释为下一期一定不出0。
        任何合法取值只能暂不优先，不能因折线形态宣称一定不出；不做硬性排除，不机械追涨或反向下注。
        红球冷热组合按热:温:冷分析三项如何变化；蓝球冷热分析来自哪一档及其切换。

        严格按以下两个部分输出，不要Markdown、代码块、其他标题或第三部分。
        逐期特征和两个候选池的JSON数组均须写在对应标签的同一行，不换行；理由各占一行。
        一、形态规律总结
        逐期特征：{featureValues}
        形态描述：{sequenceEvidence}
        二、下期{label}推演
        倾向出现的{label}池：[]
        理由：说明每个候选对应的序列现象，不能只说看好或惯性。
        暂不优先的{label}池：[]
        理由：说明缺少形态支持的原因，不能说一定不会出现。
        逐期特征数组原样保留全部30项；中文描述和理由按本次实际数据填写，不照抄说明文字。
        两个候选池的[]可替换为候选取值中的JSON字符串数组，依据不足保留[]。
        只输出填写后的两个部分，不输出模板说明或逐期计算过程。
        【本次输出校验反馈】
        {correction}
        """;

    public static Parameters prepare(PatternFeatureAnalysisReqBo request) {
        // value 由 Java 计算，模型使用已核实的逐期事实。
        var draws = request.getObservations().stream()
            .map(observation -> draw(observation, request.getCode()))
            .toList();
        return new Parameters(request, draws);
    }

    private static Map<String, Object> draw(Observation observation, String featureCode) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("position", observation.getPosition());
        row.put("period", observation.getPeriod());
        row.put("redBalls", observation.getRedBalls());
        row.put("blueBall", observation.getBlueBall());
        row.put("value", observation.getValue());
        var prior = observation.getPriorColdHot();
        if (prior != null) {
            row.put("priorColdHot", "blueColdWarmHot".equals(featureCode)
                ? Map.of("blueHotBalls", prior.getBlueHotBalls(),
                    "blueWarmBalls", prior.getBlueWarmBalls(), "blueColdBalls", prior.getBlueColdBalls())
                : Map.of("redHotBalls", prior.getRedHotBalls(),
                    "redWarmBalls", prior.getRedWarmBalls(), "redColdBalls", prior.getRedColdBalls()));
        }
        return row;
    }

    public static final class Parameters {
        private final PatternFeatureAnalysisReqBo request;
        private final List<Map<String, Object>> draws;

        private Parameters(PatternFeatureAnalysisReqBo request, List<Map<String, Object>> draws) {
            this.request = request;
            this.draws = draws;
        }

        public Map<String, Object> withFeedback(String correction) {
            Map<String, Object> parameters = new LinkedHashMap<>();
            parameters.put("label", request.getLabel());
            parameters.put("definition", request.getDefinition());
            parameters.put("valueFormat", valueFormat(request.getCode()));
            parameters.put("allowed", JSON.toJSONString(request.getAllowedValues()));
            parameters.put("draws", JSON.toJSONString(draws));
            parameters.put("sequenceEvidence", PatternSequenceEvidence.describe(request));
            parameters.put("sequenceContext", PatternSequenceEvidence.context(request));
            parameters.put("summaryRule", PatternSequenceEvidence.requiresExactSummary(request)
                ? "蓝球类别的形态描述必须逐字使用程序核实的走势事实；理由只写未来延续或切换假设，"
                    + "不重新叙述历史次数、期号或序列，不使用最近、过去、此前、历史或几期等历史叙述。"
                : "形态描述以已核实走势事实为依据，可补充30期背景。");
            parameters.put("featureValues", JSON.toJSONString(request.getObservations().stream()
                .map(Observation::getValue).toList()));
            parameters.put("correction", StringUtils.defaultIfEmpty(correction, "按要求直接输出两个部分。"));
            return parameters;
        }
    }

    private static String valueFormat(String featureCode) {
        return switch (featureCode) {
            case "span" -> "value已是最大红球减最小红球的精确整数字符串，例如\"21\"，原样引用，不改成区间。";
            case "sumRange" -> "value已是六个红球和值对应的候选闭区间，例如\"97-102\"，原样引用，不改成和值本身。";
            case "sumTail" -> "value已是六个红球和值%10的字符串，原样引用；不是号码尾数。";
            case "tail" -> "value已是0尾到9尾十项计数的冒号连接字符串，合计6，原样引用；候选池填尾数\"0\"到\"9\"，不是计数向量。";
            case "coldWarmHot" -> "value已按该行priorColdHot计算热:温:冷三项计数，合计6，原样引用；禁止用最新池倒推过去。";
            case "zone1Count", "zone2Count", "zone3Count" -> "value是该区当期开出的红球个数，0到6的字符串。按实际个数观察低位维持、短暂上探、回落或跳变；不是出现/未出现标记。";
            case "blueOddEven", "blueBigSmall", "blueBigSmallOddEven", "blueRatio012", "blueColdWarmHot" ->
                "value是单个蓝球的类别标签，直接引用；观察连续停留、交替与类别切换，不做红球比例或数量计算，也不把类别编号当成升降数值。";
            default -> "value已按定义中的先后顺序统计个数，以英文冒号连接，合计6；每期原样引用为一项JSON字符串。";
        };
    }
}
