package toolpick.backend.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import toolpick.backend.dto.DemoStatusResponse;
import toolpick.backend.repository.DemoStatusRepository;

/**
 * 개인 개발 환경에서 데이터 현황을 확인하는 API입니다.
 */
@RestController
@RequestMapping("/api/demo")
public class DemoStatusController {

    private final DemoStatusRepository statusRepository;

    public DemoStatusController(
        DemoStatusRepository statusRepository
    ) {
        this.statusRepository = statusRepository;
    }

    /**
     * GET /api/demo/status
     */
    @GetMapping("/status")
    public DemoStatusResponse getStatus() {
        return statusRepository.findStatus();
    }
}