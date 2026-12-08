package ai.spring.demo.ai.playground.client;
import ai.spring.demo.ai.playground.operations.OperationsMonitor;
import org.springframework.web.bind.annotation.*;

@RestController
public class OperationsController {
    private final OperationsMonitor monitor;
    public OperationsController(OperationsMonitor monitor) {this.monitor=monitor;}
    @GetMapping("/api/support/operations")
    public OperationsMonitor.Snapshot snapshot() {return monitor.snapshot();}
}
