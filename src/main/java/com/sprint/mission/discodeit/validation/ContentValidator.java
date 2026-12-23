package com.sprint.mission.discodeit.validation;

import com.sprint.mission.discodeit.dto.BinaryContentDto;
import com.sprint.mission.discodeit.exception.ErrorCode;
import com.sprint.mission.discodeit.exception.binarycontent.BinaryContentException;

import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class ContentValidator {

    private final Validator validator;

    public BinaryContentDto.Request validate(MultipartFile file) throws IOException {
        BinaryContentDto.Request request = new BinaryContentDto.Request(file.getOriginalFilename(), file.getContentType(),
                file.getBytes(), file.getSize());

        Set<ConstraintViolation<BinaryContentDto.Request>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            // 한 필드가 여러 검증에 걸리면 메시지를 이어 붙임
            Map<String, Object> details = violations.stream()
                    .collect(Collectors.toMap(violation -> violation.getPropertyPath().toString(),
                            ConstraintViolation::getMessage, (first, second) -> first + ", " + second));
            throw new BinaryContentException(ErrorCode.INVALID_REQUEST, details);
        }
        return request;
    }
}
