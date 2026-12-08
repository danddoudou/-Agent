package ai.spring.demo.ai.playground.rag;
import java.util.Set;
import java.util.regex.Pattern;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 跨流片段保留短引用，移除未出现在本次证据中的编号；不等价于语义事实校验。 */
public final class CitationGuard {
    private static final Pattern RULE=Pattern.compile("R[0-9]+");
    private CitationGuard(){}
    public static Flux<String> apply(Flux<String> source,Set<String> allowed) {
        return Flux.defer(()->{
            var buffer=new StringBuilder();
            return source.map(chunk->{
                var out=new StringBuilder();
                for(char ch:chunk.toCharArray()) {
                    if(buffer.isEmpty()) {if(ch=='[') buffer.append(ch);else out.append(ch);}
                    else {
                        buffer.append(ch);
                        if(ch==']') {
                            String id=buffer.substring(1,buffer.length()-1);
                            out.append(RULE.matcher(id).matches() && !allowed.contains(id) ? "（引用未核实）" : buffer.toString());buffer.setLength(0);
                        }else if(buffer.length()>16 || ch=='\n'){out.append(buffer);buffer.setLength(0);}
                    }
                }
                return out.toString();
            }).concatWith(Mono.fromSupplier(buffer::toString)).filter(s->!s.isEmpty());
        });
    }
}
