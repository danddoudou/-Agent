package ai.spring.demo.ai.playground.security;

import ai.spring.demo.ai.playground.persistence.AccountMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 首次初始化从环境读取密码，仅保存 BCrypt 哈希；已有账号不会被重启覆盖。 */
@Component
@Order(-100)
public class AccountBootstrap implements ApplicationRunner {
    private final AccountMapper mapper;
    private final PasswordEncoder encoder;
    private final Environment environment;
    public AccountBootstrap(AccountMapper mapper,PasswordEncoder encoder,Environment environment) {
        this.mapper=mapper;this.encoder=encoder;this.environment=environment;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) {
        initialize("U1001","alice","用户 A","CUSTOMER","APP_ALICE_PASSWORD");
        initialize("U2002","bob","用户 B","CUSTOMER","APP_BOB_PASSWORD");
        initialize("S1001","support","售后客服","SUPPORT","APP_SUPPORT_PASSWORD");
    }
    private void initialize(String id,String username,String display,String role,String variable) {
        if(mapper.findById(id)!=null) return;
        String password=environment.getProperty(variable,"");
        if(password.length()<12 || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72) {
            throw new IllegalStateException("首次初始化账号需要设置环境变量 "+variable+"（至少12字符，最多72 UTF-8字节）");
        }
        mapper.insert(new AccountMapper.Account(id,username,encoder.encode(password),display,role,true));
    }
}
