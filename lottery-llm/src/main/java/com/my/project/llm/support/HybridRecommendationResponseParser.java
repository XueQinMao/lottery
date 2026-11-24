package com.my.project.llm.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.io.JsonEOFException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.type.LogicalType;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.LotteryAdjustRespBo;
import com.my.project.llm.bo.LotteryAdjustRespBo.TicketCategory;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class HybridRecommendationResponseParser {
    private static final int MIN_COMPLEX_REDS = 7;
    private static final int MAX_COMPLEX_REDS = 9;
    private static final int MIN_COMPLEX_BLUES = 2;
    private static final int MAX_COMPLEX_BLUES = 3;

    public static final String JSON_SCHEMA = """
        {
          "type": "object",
          "additionalProperties": false,
          "required": ["optimizedTicket", "recommendedTickets", "fullMatchTickets", "complexTicket"],
          "properties": {
            "optimizedTicket": {"$ref": "#/$defs/singleTicket"},
            "recommendedTickets": {"$ref": "#/$defs/twoSingleTickets"},
            "fullMatchTickets": {"$ref": "#/$defs/twoSingleTickets"},
            "complexTicket": {"$ref": "#/$defs/complexTicket"}
          },
          "$defs": {
            "redBall": {"type": "integer", "minimum": 1, "maximum": 33},
            "blueBall": {"type": "integer", "minimum": 1, "maximum": 16},
            "reason": {"type": "string", "minLength": 1, "maxLength": 25},
            "singleTicket": {
              "type": "object",
              "additionalProperties": false,
              "required": ["redBalls", "blueBall", "reason"],
              "properties": {
                "redBalls": {"type": "array", "minItems": 6, "maxItems": 6, "items": {"$ref": "#/$defs/redBall"}},
                "blueBall": {"$ref": "#/$defs/blueBall"},
                "reason": {"$ref": "#/$defs/reason"}
              }
            },
            "twoSingleTickets": {
              "type": "array",
              "minItems": 2,
              "maxItems": 2,
              "items": {"$ref": "#/$defs/singleTicket"}
            },
            "complexTicket": {
              "type": "object",
              "additionalProperties": false,
              "required": ["redBalls", "blueBalls", "reason"],
              "properties": {
                "redBalls": {"type": "array", "minItems": %s, "maxItems": %s, "items": {"$ref": "#/$defs/redBall"}},
                "blueBalls": {"type": "array", "minItems": %s, "maxItems": %s, "items": {"$ref": "#/$defs/blueBall"}},
                "reason": {"$ref": "#/$defs/reason"}
              }
            }
          }
        }
        """.formatted(MIN_COMPLEX_REDS, MAX_COMPLEX_REDS, MIN_COMPLEX_BLUES, MAX_COMPLEX_BLUES);
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
        .withCoercionConfig(LogicalType.Textual, config -> config
            .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
            .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
        .build();
    private static final Pattern JSON_FENCE = Pattern.compile("^```(?:json)?[ \\t]*\\R", Pattern.CASE_INSENSITIVE);

    private HybridRecommendationResponseParser() { }

    private static Response parseResponse(String content) {
        require(StringUtils.isNotBlank(content), "模型返回内容为空");
        String json = content.strip();
        var fence = JSON_FENCE.matcher(json);
        if (fence.find()) {
            json = json.substring(fence.end()).strip();
            if (json.endsWith("```")) json = json.substring(0, json.length() - 3).stripTrailing();
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (JsonProcessingException failure) {
            boolean incomplete = failure instanceof JsonEOFException || (json.startsWith("{") && !json.endsWith("}"));
            String message = incomplete
                ? "推荐模型返回的 JSON 不完整" : "模型返回的 JSON 格式不正确";
            throw new IllegalStateException(message, failure);
        }
        var object = switch (root) {
            case ObjectNode value -> value;
            case ArrayNode array -> wrapRecommendationArray(array);
            case null, default -> throw new IllegalStateException("模型返回的 JSON 顶层必须是推荐对象");
        };
        try {
            return MAPPER.treeToValue(object, Response.class);
        } catch (JsonMappingException failure) {
            String path = fieldPath(failure);
            String message = path.isEmpty() ? "模型返回的推荐对象不符合结构约定"
                : "模型返回的字段 " + path + " 不符合结构约定";
            throw new IllegalStateException(message, failure);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("模型返回的推荐对象不符合结构约定", failure);
        }
    }

    private static String fieldPath(JsonMappingException failure) {
        var path = new StringBuilder();
        for (var segment : failure.getPath()) {
            if (segment.getFieldName() != null) {
                if (!path.isEmpty()) path.append('.');
                path.append(segment.getFieldName());
            } else {
                path.append('[').append(segment.getIndex()).append(']');
            }
        }
        return path.toString();
    }

    private static ObjectNode wrapRecommendationArray(ArrayNode array) {
        require(array.size() == HybridRecommendationInput.SINGLE_COUNT + 1,
            "模型返回的推荐数组必须包含五组单式和一组复式");
        for (int index = 0; index < array.size(); index++) {
            require(array.get(index).isObject(), "模型返回的推荐数组第 %d 项必须是票组对象".formatted(index + 1));
        }
        // 模型按提示词中的组别顺序输出扁平数组时，位置对应各票组。
        var object = MAPPER.createObjectNode();
        object.set("optimizedTicket", array.get(0));
        object.putArray("recommendedTickets").add(array.get(1)).add(array.get(2));
        object.putArray("fullMatchTickets").add(array.get(3)).add(array.get(4));
        object.set("complexTicket", array.get(5));
        return object;
    }

    public static LotteryAdjustRespBo parse(HybridRecommendationInput input, String content) {
        var response = parseResponse(content);
        require(response != null && response.optimizedTicket() != null, "缺少优化号码");
        require(response.recommendedTickets() != null
            && response.recommendedTickets().size() == HybridRecommendationInput.RECOMMENDED_COUNT, "推荐号码必须为两组");
        require(response.fullMatchTickets() != null
            && response.fullMatchTickets().size() == HybridRecommendationInput.FULL_MATCH_COUNT, "全特征命中号码必须为两组");

        var optimizedTicket = single(response.optimizedTicket(), TicketCategory.OPTIMIZED);
        var seed = input.optimizationSeed();
        optimizedTicket.setOriginalRedBalls(seed.redBalls());
        optimizedTicket.setOriginalBlueBall(seed.blueBall());
        var singles = Stream.of(
                Stream.of(optimizedTicket),
                response.recommendedTickets().stream().map(ticket -> single(ticket, TicketCategory.RECOMMENDED)),
                response.fullMatchTickets().stream().map(ticket -> single(ticket, TicketCategory.FULL_MATCH)))
            .flatMap(Function.identity())
            .toList();

        var complexNumbers = response.complexTicket();
        require(complexNumbers != null, "缺少复式");
        LotteryTicketValidator.numbers(sorted(complexNumbers.redBalls()), MIN_COMPLEX_REDS, MAX_COMPLEX_REDS, 33);
        LotteryTicketValidator.numbers(sorted(complexNumbers.blueBalls()), MIN_COMPLEX_BLUES, MAX_COMPLEX_BLUES, 16);
        var complex = new LotteryAdjustRespBo.ComplexTicket();
        complex.setName("复式推荐");
        complex.setRedBalls(List.copyOf(complexNumbers.redBalls()));
        complex.setBlueBalls(List.copyOf(complexNumbers.blueBalls()));
        complex.setTotalBets(LotteryTicketValidator.combinations(complex.getRedBalls().size(), 6) * complex.getBlueBalls().size());
        complex.setBasis(reason(complexNumbers.reason()));

        var pack = new LotteryAdjustRespBo.FinalRecommendation();
        pack.setSingleTickets(List.of());
        pack.setComplexTicket(complex);
        var result = new LotteryAdjustRespBo();
        result.setAdjustedTickets(singles);
        result.setFinalRecommendation(pack);
        return result;
    }

    private static LotteryAdjustRespBo.AdjustedTicket single(Single numbers, TicketCategory category) {
        require(numbers != null, "单式为空");
        LotteryTicketValidator.checkSingle(sorted(numbers.redBalls()), numbers.blueBall());
        var ticket = new LotteryAdjustRespBo.AdjustedTicket();
        ticket.setCategory(category);
        ticket.setAdjustedRedBalls(List.copyOf(numbers.redBalls()));
        ticket.setAdjustedBlueBall(numbers.blueBall());
        ticket.setReason(reason(numbers.reason()));
        return ticket;
    }

    private static String reason(String text) {
        require(StringUtils.isNotBlank(text), "缺少推荐理由");
        return text;
    }

    private static List<Integer> sorted(List<Integer> numbers) {
        require(numbers != null && numbers.stream().noneMatch(Objects::isNull), "号码列表为空或包含空号码");
        return numbers.stream().sorted().toList();
    }

    private static void require(boolean condition, String error) {
        if (!condition) throw new IllegalStateException(error);
    }

    private record Response(Single optimizedTicket, List<Single> recommendedTickets,
                            List<Single> fullMatchTickets, Complex complexTicket) { }
    private record Single(List<Integer> redBalls, Integer blueBall, String reason) { }
    private record Complex(List<Integer> redBalls, List<Integer> blueBalls, String reason) { }
}
