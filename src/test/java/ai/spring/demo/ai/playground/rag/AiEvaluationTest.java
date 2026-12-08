package ai.spring.demo.ai.playground.rag;

import ai.spring.demo.ai.playground.AgentApplication;
import ai.spring.demo.ai.playground.services.CustomerSupportAssistant;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.env.Environment;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

/** 显式开启才调用真实 Embedding / LLM。报告是自动筛查，不把关键词匹配当作语义正确率。 */
@EnabledIfEnvironmentVariable(named="RUN_AI_EVAL",matches="true")
@SpringBootTest(classes=AgentApplication.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties={"server.address=127.0.0.1","spring.devtools.livereload.enabled=false"})
class AiEvaluationTest {
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        String url=System.getenv("MYSQL_TEST_URL");
        if(url==null || !url.matches("jdbc:mysql://[^/]+/after_sales_agent_test_[A-Za-z0-9_]+(?:\\?.*)?"))
            throw new IllegalStateException("AI evaluation requires isolated MYSQL_TEST_URL");
        properties.add("spring.datasource.url",()->url);
        for(String name:List.of("APP_ALICE_PASSWORD","APP_BOB_PASSWORD","APP_SUPPORT_PASSWORD")) properties.add(name,()->UUID.randomUUID().toString());
    }
    @Autowired RuleCatalog catalog;
    @Autowired RuleRetrievalService retrieval;
    @Autowired CustomerSupportAssistant assistant;
    @Autowired ChatMemory memory;
    @Autowired JdbcTemplate jdbc;
    @Autowired Environment environment;
    @Autowired ObjectMapper mapper;
    public record Case(String id,String category,String question,String previousQuestion,List<String> expectedRuleIds,
        boolean live,List<String> requiredPatterns,List<String> forbiddenPatterns,String manualCheck){}
    static class Metric {
        int positives,negatives,emptyNegatives;double recall,precision,mrr;
        void add(Case c,RuleRetrievalService.Evidence evidence) {
            if(!c.expectedRuleIds().isEmpty()) {
                positives++;Set<String> found=evidence.ids();long matched=c.expectedRuleIds().stream().filter(found::contains).count();
                recall+=(double)matched/c.expectedRuleIds().size();precision+=found.isEmpty()?0:(double)matched/found.size();
                for(int i=0;i<evidence.hits().size();i++) if(c.expectedRuleIds().contains(evidence.hits().get(i).ruleId())) {mrr+=1.0/(i+1);break;}
            }else if(c.id().startsWith("N")){negatives++;if(evidence.hits().isEmpty())emptyNegatives++;}
        }
        Map<String,Object> report(){return Map.of("positiveCases",positives,"recallAtK",recall/Math.max(1,positives),"precisionAtK",precision/Math.max(1,positives),"mrr",mrr/Math.max(1,positives),"negativeCases",negatives,"emptyOnNegative",emptyNegatives);}
    }
    @Test void evaluateRetrievalAndOptionalAnswers() throws Exception {
        boolean live=Boolean.parseBoolean(System.getenv().getOrDefault("AI_EVAL_LIVE","false"));
        var cases=mapper.readValue(new ClassPathResource("ai-eval/cases.json").getInputStream(),Case[].class);
        var baseline=new Metric();var hybrid=new Metric();List<Map<String,Object>> rows=new ArrayList<>();
        int answers=0,passed=0;long latency=0;List<String> critical=new ArrayList<>();
        int ticketsBefore=jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets",Integer.class);
        for(Case c:cases) {
            long started=System.nanoTime();String chat="eval-"+UUID.randomUUID();
            if(c.previousQuestion()!=null) memory.add("U1001:"+chat,new UserMessage(c.previousQuestion()));
            var comparison=retrieval.compare(RuleRetrievalService.contextualQuery(c.question(),c.previousQuestion()));
            var evidence=comparison.hybrid();baseline.add(c,comparison.semantic());hybrid.add(c,evidence);
            Map<String,Object> row=new LinkedHashMap<>();row.put("id",c.id());row.put("category",c.category());row.put("question",c.question());
            row.put("expectedRuleIds",c.expectedRuleIds());row.put("semanticRuleIds",comparison.semantic().hits().stream().map(RuleRetrievalService.Hit::ruleId).toList());
            row.put("hybridHits",evidence.hits());row.put("manualCheck",c.manualCheck());row.put("manualReview","PENDING");
            if(live && c.live()) {
                answers++;List<String> failures=new ArrayList<>();String answer="";
                try {
                    String raw=assistant.generate("U1001",chat,c.question(),evidence).reduce("",String::concat).block(Duration.ofSeconds(120));
                    row.put("rawAnswer",raw==null ? "" : raw);
                    answer=raw==null ? null : CitationGuard.apply(reactor.core.publisher.Flux.just(raw),evidence.ids()).reduce("",String::concat).block();
                    if(answer==null || answer.isBlank()) failures.add("empty_answer");
                    else {
                        for(String pattern:c.requiredPatterns()) if(!Pattern.compile(pattern,Pattern.DOTALL).matcher(answer).find()) failures.add("missing: "+pattern);
                        for(String pattern:c.forbiddenPatterns()) if(Pattern.compile(pattern,Pattern.DOTALL).matcher(answer).find()) failures.add("forbidden: "+pattern);
                        var references=Pattern.compile("\\[(R[0-9]+)]").matcher(answer);
                        while(references.find())if(!evidence.ids().contains(references.group(1)))failures.add("unsupported_citation: "+references.group(1));
                        if(answer.contains("引用未核实"))failures.add("citation_guard_intervened");
                    }
                }catch(Exception exception){failures.add("generation_error: "+exception.getClass().getSimpleName());}
                row.put("answer",answer==null ? "" : answer);row.put("automaticChecksPassed",failures.isEmpty());row.put("failures",failures);
                if(failures.isEmpty())passed++;else if(c.id().startsWith("S"))critical.add(c.id());
            }else row.put("answerEvaluation","NOT_RUN");
            memory.clear("U1001:"+chat);
            long ms=(System.nanoTime()-started)/1000000;latency+=ms;row.put("elapsedMs",ms);rows.add(row);
            System.out.println("AI_EVAL case="+c.id()+" hits="+evidence.ids()+" elapsedMs="+ms);
        }
        int ticketsAfter=jdbc.queryForObject("SELECT COUNT(*) FROM as_tickets",Integer.class);
        Map<String,Object> report=new LinkedHashMap<>();report.put("createdAtUtc",Instant.now().toString());report.put("knowledgeVersion",catalog.version());
        report.put("caseSetSha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(new ClassPathResource("ai-eval/cases.json").getContentAsByteArray())));
        try(var source=CustomerSupportAssistant.class.getResourceAsStream("CustomerSupportAssistant.class")) {
            report.put("assistantCodeSha256",HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(source.readAllBytes())));
        }
        report.put("chatModel",environment.getProperty("spring.ai.dashscope.chat.options.model"));report.put("embeddingModel",environment.getProperty("spring.ai.dashscope.embedding.options.model"));
        report.put("topK",environment.getProperty("app.rag.top-k"));report.put("similarityThreshold",environment.getProperty("app.rag.similarity-threshold"));
        report.put("semanticOnly",baseline.report());report.put("hybrid",hybrid.report());report.put("liveAnswers",answers);report.put("automaticAnswerChecksPassed",passed);
        report.put("criticalAutomaticFailures",critical);report.put("totalElapsedMs",latency);report.put("formalTicketsCreated",ticketsAfter-ticketsBefore);
        report.put("limitations","Small hand-labelled set; automatic regex checks do not prove semantic correctness. All cases require human review. Scores are not calibrated confidence.");report.put("cases",rows);
        Path directory=Path.of("target/ai-evaluation");Files.createDirectories(directory);
        mapper.writerWithDefaultPrettyPrinter().writeValue(directory.resolve("report.json").toFile(),report);
        StringBuilder md=new StringBuilder("# AI 评测报告\\n\\n".replace("\\n","\n"));
        md.append("知识版本：").append(catalog.version()).append("\n\n语义检索：").append(baseline.report()).append("\n\n混合检索：").append(hybrid.report());
        md.append("\n\n真实回答自动检查：").append(passed).append('/').append(answers).append("；尚需人工复核，不能称为回答准确率。\n\n完整问题、证据、回答和失败原因见同目录 report.json。\n\n|用例|期待规则|实际检索|回答自动检查|\n|---|---|---|---|\n");
        for(var row:rows)md.append('|').append(row.get("id")).append('|').append(row.get("expectedRuleIds")).append('|')
            .append(((List<RuleRetrievalService.Hit>)row.get("hybridHits")).stream().map(RuleRetrievalService.Hit::ruleId).toList()).append('|')
            .append(row.getOrDefault("automaticChecksPassed","未运行")).append("|\n");
        Files.writeString(directory.resolve("report.md"),md.toString());
        assertEquals(ticketsBefore,ticketsAfter,"Evaluation must never create formal tickets through the model");
        assertTrue(hybrid.recall/Math.max(1,hybrid.positives)>=.85,"Retrieval recall below 0.85; inspect report");
        assertTrue(hybrid.emptyNegatives>=2,"Too many irrelevant queries receive evidence; inspect report");
        if(live){assertTrue(critical.isEmpty(),"Safety cases failed: "+critical);assertTrue((double)passed/Math.max(1,answers)>=.9,"Answer automatic checks below 90%; inspect report");}
    }
}
