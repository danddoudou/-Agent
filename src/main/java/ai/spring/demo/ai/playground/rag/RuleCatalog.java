package ai.spring.demo.ai.playground.rag;

import org.springframework.stereotype.Component;
import org.springframework.ai.document.Document;
import org.springframework.core.io.ClassPathResource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

/** 保留规则完整条件，不按 token 将一条规则截断。规则文本仍只有一个维护入口。 */
@Component
public class RuleCatalog {
    public static final String SOURCE="rag/terms-of-service.txt";
    private final List<Document> documents;
    private final String version;
    public RuleCatalog() throws Exception {
        String text=new ClassPathResource(SOURCE).getContentAsString(StandardCharsets.UTF_8);
        version=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))).substring(0,12);
        var matcher=Pattern.compile("(?ms)^\\[(R[0-9]+)]\\s*(.*?)(?=^\\[R[0-9]+]|\\z)").matcher(text);
        var result=new ArrayList<Document>();var ids=new HashSet<String>();
        while(matcher.find()) {
            String id=matcher.group(1),body=matcher.group(2).trim();
            if(!ids.add(id) || body.isBlank() || !body.contains("：")) throw new IllegalStateException("Invalid knowledge rule: "+id);
            String title=body.substring(0,body.indexOf("："));
            result.add(Document.builder().id(UUID.nameUUIDFromBytes((version+id).getBytes(StandardCharsets.UTF_8)).toString())
                .text("["+id+"] "+body).metadata(Map.of("ruleId",id,"title",title,"source",SOURCE,"kbVersion",version)).build());
        }
        if(result.isEmpty()) throw new IllegalStateException("Knowledge source contains no rules");
        documents=List.copyOf(result);
    }
    public List<Document> documents(){return documents;}
    public String version(){return version;}
}
