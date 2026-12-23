package com.sprint.mission.discodeit.service.basic;

import com.sprint.mission.discodeit.dto.BinaryContentDto;
import com.sprint.mission.discodeit.dto.UserDto;
import com.sprint.mission.discodeit.entity.BinaryContent;
import com.sprint.mission.discodeit.entity.User;
import com.sprint.mission.discodeit.exception.user.UserAlreadyExistsException;
import com.sprint.mission.discodeit.exception.user.UserNotFoundException;
import com.sprint.mission.discodeit.mapper.UserMapper;
import com.sprint.mission.discodeit.repository.BinaryContentRepository;
import com.sprint.mission.discodeit.repository.UserRepository;
import com.sprint.mission.discodeit.storage.BinaryContentStorage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private BinaryContentRepository binaryContentRepository;

    @Mock
    private BinaryContentStorage storage;

    @Mock
    private UserMapper mapper;

    @InjectMocks
    private BasicUserService userService;

    @Test
    @DisplayName("유저명이나 이메일이 중복되지 않은 경우 가입 후 ID를 발급받는다.")
    void create_user_success_test() {
        // given
        UserDto.CreateRequest request = new UserDto.CreateRequest("김지태",
                "ndrvd2001@example.com", "650808lee!");
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);

        User savedUser = new User();
        savedUser.setId(UUID.randomUUID());
        savedUser.setUsername("김지태");
        savedUser.setEmail("ndrvd2001@example.com");
        savedUser.setPassword("650808lee!");
        BinaryContentDto.Response profile = new BinaryContentDto.Response(UUID.randomUUID(), "photo.jpg",
                10L, "image/jpg");
        UserDto.Response response = new UserDto.Response(savedUser.getId(), "김지태",
                "ndrvd2001@example.com", profile, true);
        when(userRepository.existsByUsernameOrEmail(request.getUsername(), request.getEmail())).thenReturn(false);
        when(userRepository.save(any(User.class))).thenReturn(savedUser);
        when(binaryContentRepository.save(any(BinaryContent.class)))
                .thenReturn(new BinaryContent("photo.jpg", 10L, "image/jpg"));
        when(mapper.toEntity(request)).thenReturn(new User());
        when(mapper.toDto(savedUser)).thenReturn(response);
        // when
        UserDto.Response result = userService.create(request, contentRequest);

        // then
        assertEquals(savedUser.getId(), result.getId());
        assertEquals("김지태", result.getUsername());
        assertEquals("ndrvd2001@example.com", result.getEmail());
        assertEquals(true, result.getOnline());
    }

    @Test
    @DisplayName("유저명이나 이메일이 중복되는 경우 예외가 발생한다.")
    void create_user_fail_test() {
        // given
        UserDto.CreateRequest request = new UserDto.CreateRequest("김지태",
                "ndrvd2001@example.com", "650808lee!");
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);

        when(userRepository.existsByUsernameOrEmail(request.getUsername(), request.getEmail())).thenReturn(true);
        // when, then
        assertThrows(UserAlreadyExistsException.class, () -> userService.create(request, contentRequest));
    }

    @Test
    @DisplayName("유저명이나 이메일이 중복되지 않는 경우 정보 갱신이 성공한다.")
    void update_user_success_test() {
        // given
        UUID id = UUID.randomUUID();
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);
        UserDto.UpdateRequest request = new UserDto.UpdateRequest("유지태", "ndrvd2003@example.com", "qwer1234");
        User updated = new User();
        updated.setId(id);
        updated.setUsername("유지태");
        updated.setEmail("ndrvd2003@example.com");
        updated.setPassword("qwer1234");
        UserDto.Response response = new UserDto.Response(id, "유지태", "ndrvd2003@example.com", null, true);
        when(userRepository.findById(id)).thenReturn(Optional.of(new User()));
        when(userRepository.existsByUsernameAndIdNot(request.getNewUsername(), id)).thenReturn(false);
        when(userRepository.existsByEmailAndIdNot(request.getNewEmail(), id)).thenReturn(false);
        when(binaryContentRepository.save(any(BinaryContent.class)))
                .thenReturn(new BinaryContent("photo.jpg", 10L, "image/jpg"));
        when(userRepository.save(any(User.class))).thenReturn(updated);
        when(mapper.toDto(updated)).thenReturn(response);

        // when
        UserDto.Response result = userService.update(id, contentRequest, request);

        // then
        assertEquals(id, result.getId());
        assertEquals("유지태", result.getUsername());
        assertEquals("ndrvd2003@example.com", result.getEmail());
        assertEquals(true, result.getOnline());
    }

    @Test
    @DisplayName("해당 id의 유저가 존재하지 않는 경우 예외 발생")
    void update_user_fail_test1() {
        // given
        UUID id = UUID.randomUUID();
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);
        UserDto.UpdateRequest request = new UserDto.UpdateRequest("유지태", "ndrvd2003@example.com", "qwer1234");
        when(userRepository.findById(id)).thenReturn(Optional.empty());

        // when, then
        assertThrows(UserNotFoundException.class, () -> userService.update(id, contentRequest, request));
    }

    @Test
    @DisplayName("중복되는 유저명을 가진 사용자가 존재할 경우 예외 발생")
    void update_user_fail_test2() {
        // given
        UUID id = UUID.randomUUID();
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);
        UserDto.UpdateRequest request = new UserDto.UpdateRequest("유지태", "ndrvd2003@example.com", "qwer1234");
        when(userRepository.findById(id)).thenReturn(Optional.of(new User()));
        when(userRepository.existsByUsernameAndIdNot(request.getNewUsername(), id)).thenReturn(true);

        // when, then
        assertThrows(UserAlreadyExistsException.class, () -> userService.update(id, contentRequest, request));
    }

    @Test
    @DisplayName("중복되는 이메일을 가진 사용자가 존재할 경우 예외 발생")
    void update_user_fail_test3() {
        // given
        UUID id = UUID.randomUUID();
        BinaryContentDto.Request contentRequest = new BinaryContentDto.Request("photo.jpg",
                "image/jpg", null, 10L);
        UserDto.UpdateRequest request = new UserDto.UpdateRequest("유지태", "ndrvd2003@example.com", "qwer1234");
        when(userRepository.findById(id)).thenReturn(Optional.of(new User()));
        when(userRepository.existsByUsernameAndIdNot(request.getNewUsername(), id)).thenReturn(false);
        when(userRepository.existsByEmailAndIdNot(request.getNewEmail(), id)).thenReturn(true);

        // when, then
        assertThrows(UserAlreadyExistsException.class, () -> userService.update(id, contentRequest, request));

    }
}
