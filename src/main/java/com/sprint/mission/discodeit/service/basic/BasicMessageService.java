package com.sprint.mission.discodeit.service.basic;

import com.sprint.mission.discodeit.dto.BinaryContentDto;
import com.sprint.mission.discodeit.dto.MessageDto;
import com.sprint.mission.discodeit.entity.BinaryContent;
import com.sprint.mission.discodeit.entity.Channel;
import com.sprint.mission.discodeit.entity.Message;
import com.sprint.mission.discodeit.entity.User;
import com.sprint.mission.discodeit.mapper.MessageMapper;
import com.sprint.mission.discodeit.repository.BinaryContentRepository;
import com.sprint.mission.discodeit.repository.ChannelRepository;
import com.sprint.mission.discodeit.repository.MessageRepository;
import com.sprint.mission.discodeit.repository.UserRepository;
import com.sprint.mission.discodeit.service.MessageService;
import com.sprint.mission.discodeit.storage.BinaryContentStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BasicMessageService implements MessageService {
    private final MessageRepository messageRepository;
    private final ChannelRepository channelRepository;
    private final UserRepository userRepository;
    private final BinaryContentRepository binaryContentRepository;
    private final BinaryContentStorage binaryContentStorage;
    private final MessageMapper messageMapper;

    @Override
    @Transactional
    public MessageDto.Response create(MessageDto.Request request, List<BinaryContentDto.Request> attachments) {
        // 채널 조회
        Channel channel = channelRepository.findById(request.getChannelId())
                .orElseThrow(() -> new NoSuchElementException("해당 id의 채널이 없음"));
        User author = userRepository.findById(request.getAuthorId())
                .orElseThrow(() -> new NoSuchElementException("해당 id의 유저가 없음"));

        Message message = new Message();
        message.setContent(request.getContent());
        message.setChannel(channel);
        message.setAuthor(author);

        Optional.ofNullable(attachments)
                .orElse(List.of())
                .stream()
                .map(this::saveAttachments)
                .forEach(message.getAttachments()::add);

        Message savedMessage = messageRepository.save(message);
        MessageDto.Response response = messageMapper.toDto(savedMessage);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public Message find(UUID messageId) {
        Message message = messageRepository.findById(messageId)
                .orElseThrow(() -> new NoSuchElementException("해당 id의 메시지를 찾을 수 없음"));
        return message;
    }

    @Override
    @Transactional
    public MessageDto.Response update(UUID messageId, MessageDto.Request request) {
        Message message = find(messageId);
        message.update(request.getContent());
        Message updatedMessage = messageRepository.saveAndFlush(message); // updatedAt은 flush 시점에 채워지므로 변환 전에 반영
        MessageDto.Response response = messageMapper.toDto(updatedMessage);
        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public Slice<MessageDto.Response> findMessagesByCursor(UUID channelId, Instant cursor, Pageable pageable) {
        if (!channelRepository.existsById(channelId)) {
            throw new NoSuchElementException("해당 id의 채널이 없음");
        }
        Slice<Message> messages;
        if (cursor == null) {
            messages = messageRepository.findAllByChannelIdOrderByCreatedAtDesc(channelId, pageable);
        } else {
            messages = messageRepository.findAllByChannelIdAndCreatedAtLessThanOrderByCreatedAtDesc(channelId, cursor, pageable);
        }
        return messages.map(messageMapper::toDto);
    }

    @Override
    @Transactional
    public void delete(UUID messageId) {
        messageRepository.delete(find(messageId));
    }

    private BinaryContent saveAttachments(BinaryContentDto.Request content) {
        BinaryContent saved = binaryContentRepository
                .save(new BinaryContent(content.getFilename(), content.getSize(), content.getContentType()));
        binaryContentStorage.put(saved.getId(), content.getBytes());
        return saved;
    }
}
