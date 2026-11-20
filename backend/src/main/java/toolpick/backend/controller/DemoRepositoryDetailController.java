package toolpick.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import toolpick.backend.dto.DemoRepositoryDetail;
import toolpick.backend.service.DemoRepositoryDetailService;

/** 수집된 저장소의 상세와 관측된 주간 스타 순변화를 조회합니다. */
@RestController
@RequestMapping("/api/demo")
public class DemoRepositoryDetailController {
    private final DemoRepositoryDetailService detailService;

    public DemoRepositoryDetailController(DemoRepositoryDetailService detailService) {
        this.detailService = detailService;
    }

    @GetMapping("/repository")
    public DemoRepositoryDetail detail(@RequestParam("name") String name) {
        try {
            return detailService.findDetail(name).orElseThrow(() -> new ResponseStatusException(
                HttpStatus.NOT_FOUND, "저장소를 찾을 수 없습니다."));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }
}
