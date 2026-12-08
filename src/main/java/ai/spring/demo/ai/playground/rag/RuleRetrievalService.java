package ai.spring.demo.ai.playground.rag;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.*;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class RuleRetrievalService {
    private final VectorStore vectorStore;
    private final RuleCatalog catalog;
    private final int topK;
    private final double threshold;
    private static final Map<String,List<String>> ALIASES=Map.of(
        "R1",List.of("退货","无理由","不想要","买重复","定制","刻字","包装","七天","7天"),
        "R2",List.of("换货","换新","质量问题","缺货","照片","十五天","15天"),
        "R3",List.of("维修","保修","修理","修好","坏了","故障","进水","报价","一年","365"),
        "R4",List.of("运费","邮费","邮资","寄回费用","往返费用","谁出","包邮"),
        "R5",List.of("退款","到账","原路","工作日","验收","退钱"));
    public RuleRetrievalService(VectorStore vectorStore,RuleCatalog catalog,
        @Value("${app.rag.top-k:3}") int topK,@Value("${app.rag.similarity-threshold:0.65}") double threshold) {
        if(topK<1 || topK>5 || threshold<0 || threshold>1) throw new IllegalArgumentException("Invalid RAG search configuration");
        this.vectorStore=vectorStore;this.catalog=catalog;this.topK=topK;this.threshold=threshold;
    }
    public record Hit(String ruleId,String title,String source,String version,String text,double semanticScore,double lexicalScore,double score){}
    public record Evidence(String query,List<Hit> hits) {
        public Set<String> ids(){return hits.stream().map(Hit::ruleId).collect(Collectors.toSet());}
        public String context(){
            if(hits.isEmpty()) return "本次未检索到足够相关的规则。回答政策问题时说明当前规则未覆盖，不能编造政策；订单和工单状态仍使用工具查询。";
            return hits.stream().map(h->h.text()+"\n来源："+h.source()+"；版本："+h.version()).collect(Collectors.joining("\n\n"));
        }
        public String footer(){
            if(hits.isEmpty()) return "";
            return "\n\n---\n本次检索依据（模拟规则，不代表每条都适用）：\n"+hits.stream()
                .map(h->"- ["+h.ruleId()+"] "+h.title()).collect(Collectors.joining("\n"));
        }
    }
    public record Comparison(Evidence semantic,Evidence hybrid){}
    public Evidence search(String query){return compare(query).hybrid();}
    public Comparison compare(String query) {
        String normalized=query==null ? "" : query.strip();
        if(normalized.isEmpty()) return new Comparison(new Evidence("",List.of()),new Evidence("",List.of()));
        if(normalized.length()>5000) normalized=normalized.substring(0,5000);
        // 查询只包含公开规则，不把订单/用户数据写入知识库。元数据过滤条件由服务器构造。
        List<Document> found=vectorStore.similaritySearch(SearchRequest.builder().query(normalized).topK(catalog.documents().size())
            .similarityThreshold(threshold).filterExpression("source == '"+RuleCatalog.SOURCE+"' && kbVersion == '"+catalog.version()+"'").build());
        Map<String,Double> semantic=new HashMap<>();
        for(Document doc:found) {
            if(!catalog.version().equals(doc.getMetadata().get("kbVersion")) || !RuleCatalog.SOURCE.equals(doc.getMetadata().get("source"))) continue;
            double score=doc.getScore()==null ? 0 : doc.getScore();
            if(score>=threshold) semantic.merge(String.valueOf(doc.getMetadata().get("ruleId")),score,Math::max);
        }
        List<Hit> hits=new ArrayList<>();
        for(Document doc:catalog.documents()) {
            String id=String.valueOf(doc.getMetadata().get("ruleId"));
            int matches=0;
            for(String alias:ALIASES.getOrDefault(id,List.of())) if(normalized.contains(alias)) matches++;
            double lexical=Math.min(1,matches*0.35),vector=semantic.getOrDefault(id,0.0);
            if(vector==0 && lexical==0) continue;
            // 只使用可信目录中的正文，即使向量结果正文或元数据被污染也不注入任意指令。
            hits.add(new Hit(id,String.valueOf(doc.getMetadata().get("title")),RuleCatalog.SOURCE,catalog.version(),doc.getText(),vector,lexical,0.7*vector+0.3*lexical));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed().thenComparing(Hit::ruleId));
        var semanticHits=hits.stream().filter(h->h.semanticScore()>0).sorted(Comparator.comparingDouble(Hit::semanticScore).reversed().thenComparing(Hit::ruleId)).limit(topK).toList();
        return new Comparison(new Evidence(normalized,semanticHits),new Evidence(normalized,List.copyOf(hits.subList(0,Math.min(topK,hits.size())))));
    }
    public static String contextualQuery(String question,String previousQuestion) {
        if(previousQuestion==null || previousQuestion.isBlank() || !question.matches("(?s)^(那|这个|这种|它|刚才|上面|还要|还需要).*")) return question;
        String previous=previousQuestion.length()>1000 ? previousQuestion.substring(0,1000) : previousQuestion;
        return previous+"\n用户追问："+question;
    }
}
