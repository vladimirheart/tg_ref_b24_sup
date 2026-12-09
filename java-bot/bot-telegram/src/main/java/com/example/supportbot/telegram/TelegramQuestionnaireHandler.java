package com.example.supportbot.telegram;

import com.example.supportbot.entity.Channel;
import com.example.supportbot.service.*;
import com.example.supportbot.service.PanelRuntimeConfigClient.*;
import com.example.supportbot.settings.BotSettingsService;
import com.example.supportbot.settings.dto.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.io.InputStream;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.telegram.telegrambots.meta.api.methods.send.SendMessage;
import org.telegram.telegrambots.meta.api.objects.Message;
import org.telegram.telegrambots.meta.api.objects.Update;
import org.telegram.telegrambots.meta.api.objects.replykeyboard.ReplyKeyboardRemove;

/** Selected BUSINESS transport state; legacy/general-only stay with SupportBot. */
@Component
public class TelegramQuestionnaireHandler {
    static final String SESSION_PLATFORM="telegram-questionnaire-v1";
    private final RuntimeConfigService runtime;
    private final BotSettingsService settings;
    private final BotSessionStoreService store;
    private final TicketService tickets;
    private final BlacklistService blacklist;
    private final AttachmentService attachments;

    public TelegramQuestionnaireHandler(RuntimeConfigService runtime,BotSettingsService settings,BotSessionStoreService store,
                                        TicketService tickets,BlacklistService blacklist,AttachmentService attachments) {
        this.runtime=runtime;this.settings=settings;this.store=store;this.tickets=tickets;this.blacklist=blacklist;this.attachments=attachments;
    }

    /** true means the legacy writer/media/operator path must not process this update. */
    public boolean handle(Update update,Channel channel,Consumer<SendMessage> sender) {
        return handle(update,channel,sender,true);
    }
    public boolean handle(Update update,Channel channel,Consumer<SendMessage> sender,boolean captureBootstrap) {
        return handle(update,channel,sender,captureBootstrap,fileId->{throw new IllegalStateException("Telegram file source is unavailable");});
    }
    public boolean handle(Update update,Channel channel,Consumer<SendMessage> sender,boolean captureBootstrap,Function<String,InputStream> fileSource) {
        Message message=update.getMessage()!=null?update.getMessage():update.getEditedMessage();
        if(message==null || message.getChat()==null || !message.getChat().isUserChat()) return false;
        if(message.getFrom()==null || message.getFrom().getId()==null || message.getFrom().getId()<=0
                || !message.getFrom().getId().equals(message.getChatId()) || channel==null || channel.getId()==null || channel.getId()<=0
                || !channel.isActive() || !"telegram".equalsIgnoreCase(channel.getPlatform()))
            throw new IllegalStateException("Invalid Telegram questionnaire owner/channel");
        for(int attempt=0;attempt<3;attempt++) {
            try {return process(update,message,channel,sender,captureBootstrap,fileSource);}
            catch(ActiveTicketConflictException ex) {
                send(sender,message.getChatId(),"У вас уже есть незавершённое обращение в этом канале. Дождитесь его закрытия оператором, прежде чем создавать новое. Команда /cancel отменяет только заполнение анкеты.");return true;
            } catch(ScopedRuntimeConfigUnavailableException ex) {
                send(sender,message.getChatId(),ex.userMessage("Вопросник недоступен или изменился. Для нового выбора отправьте /start."));return true;
            } catch(SessionStateConflictException ex) {if(attempt==2) throw ex;}
        }
        throw new IllegalStateException("Unreachable questionnaire retry");
    }

    private boolean process(Update update,Message message,Channel channel,Consumer<SendMessage> sender,boolean captureBootstrap,Function<String,InputStream> fileSource) {
        var stored=store.load(SESSION_PLATFORM,channel.getId(),message.getFrom().getId(),State.class);
        Session session=stored.map(saved->new Session(saved.payload(),saved.rawPayload(),channel,message)).orElse(null);
        boolean shared=session!=null;
        if(!shared) {
            try {runtime.findChannelConfig(channel);}
            catch(ScopedRuntimeConfigUnavailableException ex) {shared=true;}
        }
        if(!shared) return false;
        String text=message.hasText()?message.getText().strip():"";
        var blocked=blacklist.getStatus(message.getFrom().getId());
        if(blocked.blacklisted()) {
            if("/unblock".equalsIgnoreCase(text)) return false;
            send(sender,message.getChatId(),"Ваш аккаунт заблокирован. Для запроса разблокировки отправьте /unblock.");return true;
        }
        if(message.getMessageId()==null || message.getMessageId()<=0) throw new IllegalStateException("Stable Telegram message ID is required");
        long id=message.getMessageId().longValue();
        if(update.getEditedMessage()!=null) {send(sender,message.getChatId(),"Редактирование ответов здесь пока недоступно. Для нового опроса — /start.");return true;}
        if(session!=null) {
            if(session.state.pendingMedia!=null) publishFollowupMedia(session,channel);
            if(id<session.state.startMessageId || (!session.state.accepted.isEmpty() && id<Collections.max(session.state.accepted)
                    && !session.state.accepted.contains(id))) {prompt(sender,session);return true;}
            if(session.state.submissionMessageId!=null && session.state.submittedTicketId==null) {
                submit(sender,session,channel);
                if(!session.state.accepted.contains(id)) {
                    send(sender,message.getChatId(),"Обращение восстанавливается. Повторите это сообщение после регистрации обращения.");
                    throw new IllegalStateException("Retry new Telegram message after pending submission");
                }
            }
            if(id==session.state.startMessageId || session.state.accepted.contains(id)) {
                if(session.complete() && session.state.submittedTicketId==null) submit(sender,session,channel);
                else prompt(sender,session);
                return true;
            }
        }
        if("/cancel".equalsIgnoreCase(text) || "/start".equalsIgnoreCase(text)) {
            if(session!=null && session.state.submittedTicketId!=null) {
                var canonical=tickets.findByTicketId(session.state.submittedTicketId);
                if(canonical.isPresent() && !Objects.equals(canonical.get().userId(),session.state.userId))
                    throw new IllegalStateException("Telegram questionnaire command has a foreign owner");
                if(canonical.isEmpty() || !Set.of("closed","resolved").contains(Objects.toString(canonical.get().status(),"").toLowerCase(Locale.ROOT))) {
                    send(sender,message.getChatId(),canonical.isEmpty()
                        ?"Обращение уже принято и ожидает регистрации. Команды /cancel и /start его не отменяют. Дождитесь регистрации обращения."
                        :"Обращение уже зарегистрировано и остаётся открытым. Команды /cancel и /start его не отменяют. Продолжайте переписку здесь; новое обращение можно создать после закрытия текущего оператором.");
                    return true;
                }
            }
            if(session!=null) {
                if(!store.deleteIfUnchanged(SESSION_PLATFORM,channel.getId(),session.state.userId,session.raw))
                    throw new SessionStateConflictException("Telegram questionnaire delete conflict");
                session=null;
            }
            if("/cancel".equalsIgnoreCase(text)) {send(sender,message.getChatId(),"Заполнение анкеты отменено.");return true;}
        }
        if(session==null) {
            if(TelegramQuestionnaireMenu.reserved(text)) {send(sender,message.getChatId(),"Для выбора вопросника отправьте /start.");return true;}
            var state=new State();state.channelId=channel.getId();state.userId=message.getFrom().getId();state.chatId=message.getChatId();
            state.startMessageId=id;state.startedAt=OffsetDateTime.now();state.username=message.getFrom().getUserName();
            state.clientName=(Objects.toString(message.getFrom().getFirstName(),"")+" "+Objects.toString(message.getFrom().getLastName(),"")).strip();
            state.catalog=runtime.questionnaireChoices(channel);state.nonce=UUID.randomUUID().toString().replace("-","").substring(0,12);
            if(captureBootstrap && !text.isBlank() && !text.startsWith("/")) {state.bootstrap=text;state.history.add(history(message,text,state.startedAt));}
            session=new Session(state,null,channel,message);save(session);
            if(!message.hasText() || hasMedia(message)) send(sender,message.getChatId(),"Сначала выберите вопросник. Вложение ещё не сохранено; отправьте его повторно вместе со свободным ответом.");
            prompt(sender,session);return true;
        }
        if(hasMedia(message)) {acceptMedia(sender,session,channel,message,fileSource);return true;}
        if(!message.hasText()) {send(sender,message.getChatId(),"Отправьте текст или поддерживаемое вложение.");return true;}
        if(session.state.selected==null) {
            var action=TelegramQuestionnaireMenu.resolve(session.state.catalog,session.state.nonce,session.state.page,text);
            if(action.isPresent()) {
                if(action.get().page()) session.state.page=(int)action.get().value();
                else {
                    session.state.selected=action.get().general()?runtime.selectGeneralQuestionnaire(channel,session.state.catalog)
                        :runtime.selectQuestionnaire(channel,session.state.catalog,action.get().value());
                    session.validateSelected();session.accept(id);
                }
                save(session);
            }
            prompt(sender,session);return true;
        }
        if(TelegramQuestionnaireMenu.reserved(text)) {prompt(sender,session);return true;}
        if(text.startsWith("/")) {prompt(sender,session);return true;}
        if(session.state.submittedTicketId!=null) {followup(sender,session,channel,message,text);return true;}
        if(session.complete()) {
            submit(sender,session,channel);
            send(sender,message.getChatId(),"Повторите новое сообщение после регистрации обращения.");
            throw new IllegalStateException("Retry new Telegram message after submission");
        }
        var question=session.flow.get(session.state.index);
        if("Назад".equalsIgnoreCase(text)) {
            if(!session.state.visited.isEmpty()) {
                int previous=session.state.visited.remove(session.state.visited.size()-1);
                for(int index=previous;index<session.flow.size();index++) session.state.answers.remove(key(session.flow.get(index)));
                session.state.index=previous;session.accept(id);session.state.history.add(history(message,text,session.state.startedAt));save(session);
            }
            prompt(sender,session);return true;
        }
        List<String> options=session.options(question);
        if(com.example.supportbot.service.SelectedQuestionnaireOptions.preset(question) && options.isEmpty()) {prompt(sender,session);return true;}
        String answer=options.isEmpty()?text:TelegramChoiceInputSupport.resolveDirectAnswer(text,options);
        if(options.isEmpty() && !question.isRequiredAnswer() && "Пропустить".equalsIgnoreCase(text)) answer="";
        else if((!options.isEmpty() && !options.contains(answer)) || (answer.isBlank() && question.isRequiredAnswer())) {
            prompt(sender,session);return true;
        }
        String answerKey=key(question);
        session.state.answers.put(answerKey,"problem".equals(answerKey)?ConversationProblemTextSupport.mergeProblemText(session.state.bootstrap,answer):answer);
        session.state.history.add(history(message,text,session.state.startedAt,!options.isEmpty()));session.accept(id);
        session.state.visited.add(session.state.index);session.state.index=session.next(question,answer);
        save(session);
        if(session.complete()) submit(sender,session,channel);else prompt(sender,session);
        return true;
    }

    private void acceptMedia(Consumer<SendMessage> sender,Session session,Channel channel,Message message,Function<String,InputStream> fileSource) {
        var state=session.state;
        if(state.selected==null) {send(sender,state.chatId,"Сначала выберите вопросник, затем отправьте вложение повторно.");prompt(sender,session);return;}
        if(state.selected.version()!=4) {send(sender,state.chatId,"В этом сохранённом опросе поддерживается только текст. Для нового опроса — /start.");return;}
        if(state.submittedTicketId!=null) {acceptFollowupMedia(sender,session,channel,message,fileSource);return;}
        if(session.complete()) {send(sender,state.chatId,"Вложения доступны во время опроса. Для нового обращения — /start.");return;}
        var question=session.flow.get(state.index);
        if(SelectedQuestionnaireOptions.preset(question) || !session.options(question).isEmpty()) {
            send(sender,state.chatId,"Выберите вариант текстом. Вложение можно отправить со свободным ответом.");prompt(sender,session);return;
        }
        if(state.history.stream().filter(e->e.attachmentPath()!=null).count()>=QuestionnaireMedia.MAX_FILES) {
            send(sender,state.chatId,"К одному обращению можно приложить до 10 файлов. Продолжите текстом.");return;
        }
        TelegramQuestionnaireMedia.Item item;
        try {item=TelegramQuestionnaireMedia.describe(message);}
        catch(IllegalArgumentException ex) {send(sender,state.chatId,"Не удалось принять вложение. Отправьте поддерживаемый непустой файл или текст.");return;}
        // Recheck the selected catalog and media writer handshake before downloading any bytes.
        var current="GENERAL".equals(state.selected.scopeKind())?runtime.selectGeneralQuestionnaire(channel,state.catalog)
            :runtime.selectQuestionnaire(channel,state.catalog,state.selected.businessId());
        if(!QuestionnaireScope.fromSelection(current).equals(QuestionnaireScope.fromSelection(state.selected)))
            throw new ScopedRuntimeConfigUnavailableException("Selected Telegram questionnaire changed");
        AttachmentService.StoredAttachment stored;
        try(InputStream input=fileSource.apply(item.fileId())) {
            stored=attachments.storeQuestionnaire(state.channelId,state.selected.businessId(),state.userId,state.catalog.catalogSha256(),message.getMessageId().longValue(),item.extension(),input);
        } catch(AttachmentService.MediaSizeException ex) {send(sender,state.chatId,"Получен пустой файл. Отправьте непустой файл. Отправьте другой файл или текст.");return;}
        catch(IOException ex) {throw new com.example.supportbot.service.InboundMediaException("telegram",ex);}
        if(stored==null || !QuestionnaireMedia.matches(stored.storageKey(),state.channelId,state.selected.businessId(),state.userId,state.catalog.catalogSha256(),message.getMessageId().longValue()))
            throw new IllegalStateException("Telegram media storage returned a foreign key");
        String answer=message.getCaption()!=null && !message.getCaption().isBlank()?message.getCaption().strip():item.fallback();
        String answerKey=key(question);
        state.answers.put(answerKey,"problem".equals(answerKey)?ConversationProblemTextSupport.mergeProblemText(state.bootstrap,answer):answer);
        state.history.add(new ConversationHistoryEntry(state.userId,answer,item.type(),stored.storageKey(),item.name(),message.getMessageId().toString(),occurredAt(message,state.startedAt)));
        session.accept(message.getMessageId().longValue());state.visited.add(state.index);state.index=session.next(question,answer);save(session);
        if(session.complete()) submit(sender,session,channel);else prompt(sender,session);
    }

    private void submit(Consumer<SendMessage> sender,Session session,Channel channel) {
        var state=session.state;
        if(state.submissionMessageId==null) {
            if(tickets.findActiveTicketForUser(state.userId,identity(state),state.channelId).isPresent())
                throw new ActiveTicketConflictException();
            var current="GENERAL".equals(state.selected.scopeKind())?runtime.selectGeneralQuestionnaire(channel,state.catalog)
                :runtime.selectQuestionnaire(channel,state.catalog,state.selected.businessId());
            if(!QuestionnaireScope.fromSelection(current).equals(QuestionnaireScope.fromSelection(state.selected)))
                throw new ScopedRuntimeConfigUnavailableException("Selected Telegram questionnaire changed");
            state.submissionMessageId=state.accepted.get(state.accepted.size()-1);save(session);
        }
        var scope=QuestionnaireScope.fromSelection(state.selected);
        List<TicketService.TicketAttributeInput> attributes=new ArrayList<>();
        for(var question:session.flow) {
            String answer=state.answers.get(key(question));
            if(answer!=null && !answer.isBlank()) attributes.add(TicketService.TicketAttributeInput.fromQuestion(question,valueId(question,answer),
                    session.options(question).isEmpty()?null:answer,answer));
        }
        var result=tickets.createConversationTicket(new ConversationTicketCreationCommand(state.userId,identity(state),state.username,state.clientName,
                new LinkedHashMap<>(state.answers),attributes,List.copyOf(state.history),channel,state.startedAt,
                eventKey(state.chatId,state.submissionMessageId),scope.businessId(),scope.scopeKind(),scope.scopeSelectionSource(),
                scope.questionTemplateId(),scope.templateSha256(),scope.catalogSha256()));
        if(result.ticketId()==null || result.ticketId().isBlank()) throw new IllegalStateException("Telegram submission lost its ticket ID");
        state.submittedTicketId=result.ticketId();save(session);
        if(tickets.usesParentReceiptDelivery()) return;
        var number=tickets.awaitClientTicketNumber(result);
        send(sender,state.chatId,number.map(n->"Спасибо! Ваше обращение №"+n+" отправлено оператору.")
                .orElse("Спасибо! Обращение принято. Номер появится после регистрации."));
    }

    private static final class ActiveTicketConflictException extends RuntimeException {}

    private void followup(Consumer<SendMessage> sender,Session session,Channel channel,Message message,String text) {
        if(!openRoot(sender,session)) return;
        var state=session.state;
        tickets.recordActiveClientMessage(new ActiveInboundClientMessageCommand(state.userId,identity(state),state.username,state.clientName,channel,
                state.submittedTicketId,text,"text",null,null,message.getMessageId().longValue(),null,null,occurredAt(message,state.startedAt)));
    }

    private boolean openRoot(Consumer<SendMessage> sender,Session session) {
        var state=session.state;var active=tickets.findActiveTicketForUser(state.userId,identity(state),state.channelId);
        if(active.isPresent() && !state.submittedTicketId.equals(active.get().getTicketId())) throw new IllegalStateException("Different active Telegram questionnaire root");
        var canonical=tickets.findByTicketId(state.submittedTicketId);
        if(canonical.isEmpty() || !Objects.equals(canonical.get().userId(),state.userId)) throw new IllegalStateException("Telegram questionnaire root is not registered");
        if(Set.of("closed","resolved").contains(Objects.toString(canonical.get().status(),"").toLowerCase(Locale.ROOT))) {
            send(sender,state.chatId,"Обращение закрыто. Для нового обращения отправьте /start.");return false;
        }
        if(active.isEmpty()) throw new IllegalStateException("Telegram questionnaire root is not active");
        return true;
    }

    private void acceptFollowupMedia(Consumer<SendMessage> sender,Session session,Channel channel,Message message,Function<String,InputStream> fileSource) {
        var state=session.state;
        if(tickets.findByTicketId(state.submittedTicketId).isEmpty()) {
            send(sender,state.chatId,"Обращение ещё регистрируется. Повторите вложение после регистрации.");return;
        }
        if(!openRoot(sender,session)) return;
        if(state.followupMediaCount+state.history.stream().filter(e->e.attachmentPath()!=null).count()>=QuestionnaireMedia.MAX_FILES) {
            send(sender,state.chatId,"К одному обращению можно приложить до 10 файлов. Продолжите текстом.");return;
        }
        if(runtime.selectedMediaAdmission(channel,state.userId,state.submittedTicketId,state.selected)==null)
            throw new ScopedRuntimeConfigUnavailableException("Selected media writer admission is unavailable");
        TelegramQuestionnaireMedia.Item item;
        try {item=TelegramQuestionnaireMedia.describe(message);}
        catch(IllegalArgumentException ex) {send(sender,state.chatId,"Файл недоступен. Отправьте другой файл.");return;}
        AttachmentService.StoredAttachment stored;
        try(InputStream input=fileSource.apply(item.fileId())) {
            stored=attachments.storeQuestionnaire(state.channelId,state.selected.businessId(),state.userId,state.catalog.catalogSha256(),
                message.getMessageId().longValue(),item.extension(),input);
        } catch(AttachmentService.MediaSizeException ex) {send(sender,state.chatId,"Получен пустой файл. Отправьте непустой файл. Отправьте другой файл или текст.");return;}
        catch(IOException ex) {throw new com.example.supportbot.service.InboundMediaException("telegram",ex);}
        if(stored==null || !QuestionnaireMedia.matches(stored.storageKey(),state.channelId,state.selected.businessId(),state.userId,state.catalog.catalogSha256(),message.getMessageId().longValue()))
            throw new IllegalStateException("Telegram follow-up media has a foreign storage key");
        String text=message.getCaption()!=null && !message.getCaption().isBlank()?message.getCaption().strip():item.fallback();
        state.pendingMedia=new ConversationHistoryEntry(state.userId,text,item.type(),stored.storageKey(),item.name(),message.getMessageId().toString(),occurredAt(message,state.startedAt));
        state.version=2; // Older consumers reject this session instead of silently dropping the prepared event.
        save(session);publishFollowupMedia(session,channel);
    }

    private void publishFollowupMedia(Session session,Channel channel) {
        var state=session.state;var entry=state.pendingMedia;
        tickets.recordActiveClientMessage(new ActiveInboundClientMessageCommand(state.userId,identity(state),state.username,state.clientName,channel,
            state.submittedTicketId,entry.text(),entry.messageType(),entry.attachmentPath(),entry.attachmentName(),Long.parseLong(entry.providerMessageId()),null,null,entry.occurredAt()));
        session.accept(Long.parseLong(entry.providerMessageId()));state.followupMediaCount++;state.pendingMedia=null;save(session);
    }

    private void prompt(Consumer<SendMessage> sender,Session session) {
        var state=session.state;
        if(state.selected==null) {
            sender.accept(SendMessage.builder().chatId(state.chatId).text(TelegramQuestionnaireMenu.text(state.catalog,state.nonce,state.page))
                    .replyMarkup(TelegramQuestionnaireMenu.keyboard(state.catalog,state.nonce,state.page)).build());return;
        }
        if(session.complete()) {send(sender,state.chatId,"Обращение уже принято или ожидает регистрации. Для нового опроса — /start.");return;}
        var question=session.flow.get(state.index);var text=new StringBuilder(Objects.toString(question.getText(),""));
        var options=session.options(question);for(int index=0;index<options.size();index++) text.append('\n').append(index+1).append(". ").append(options.get(index));
        if(options.isEmpty() && com.example.supportbot.service.SelectedQuestionnaireOptions.preset(question)) text.append("\nСейчас нет доступных вариантов. Вернитесь к предыдущему вопросу или начните новый опрос.");
        if(options.isEmpty() && !com.example.supportbot.service.SelectedQuestionnaireOptions.preset(question) && !question.isRequiredAnswer()) text.append("\nМожно пропустить: Пропустить.");
        if(state.selected.version()==4 && options.isEmpty() && !SelectedQuestionnaireOptions.preset(question)) text.append("\nМожно приложить файл, до 10 файлов за опрос.");
        if(!state.visited.isEmpty()) text.append("\nНазад — к предыдущему вопросу.");
        send(sender,state.chatId,text.toString());
    }
    private void save(Session session) {
        session.raw=store.saveIfUnchanged(SESSION_PLATFORM,session.state.channelId,session.state.userId,session.raw,session.state)
                .orElseThrow(()->new SessionStateConflictException("Telegram questionnaire changed concurrently"));
    }
    private static void send(Consumer<SendMessage> sender,long chatId,String text) {
        sender.accept(SendMessage.builder().chatId(chatId).text(text).replyMarkup(new ReplyKeyboardRemove(true)).build());
    }
    static String eventKey(long chatId,long messageId) {return "telegram-message:"+chatId+":"+messageId;}
    private static boolean hasMedia(Message message) {
        return message.hasDocument() || message.hasPhoto() || message.hasVideo() || message.hasAudio() || message.hasVoice()
                || message.hasAnimation() || message.getSticker()!=null || message.getVideoNote()!=null;
    }
    private static String identity(State state) {return state.username!=null && !state.username.isBlank()?state.username:Long.toString(state.userId);}
    private static String key(QuestionFlowItemDto question) {
        return question.getBindingKey()!=null && !question.getBindingKey().isBlank()?question.getBindingKey():question.getId();
    }
    private static String valueId(QuestionFlowItemDto question,String answer) {
        String value=question.getOptions()==null?null:question.getOptions().stream().filter(Objects::nonNull)
                .filter(option->Objects.equals(option.getLabel(),answer)).map(QuestionOptionDto::getId).findFirst().orElse(null);
        return value!=null?value:SelectedQuestionnaireOptions.preset(question)?answer:null;
    }
    private static OffsetDateTime occurredAt(Message message,OffsetDateTime fallback) {
        return message.getDate()!=null?OffsetDateTime.ofInstant(Instant.ofEpochSecond(message.getDate()),ZoneOffset.UTC):fallback;
    }
    private static ConversationHistoryEntry history(Message message,String text,OffsetDateTime fallback) { return history(message,text,fallback,false); }
    private static ConversationHistoryEntry history(Message message,String text,OffsetDateTime fallback,boolean choice) {
        return new ConversationHistoryEntry(message.getFrom().getId(),text,choice?"questionnaire_choice":"text",null,null,message.getMessageId().toString(),occurredAt(message,fallback));
    }

    public static final class State {
        public int version=1,index,page;
        public long channelId,userId,chatId,startMessageId;
        public String username,clientName,nonce,bootstrap,submittedTicketId;
        public ChoiceCatalog catalog;
        public SelectedQuestionnaire selected;
        public OffsetDateTime startedAt;
        public Long submissionMessageId;
        public ConversationHistoryEntry pendingMedia;
        public int followupMediaCount;
        public Map<String,String> answers=new LinkedHashMap<>();
        public List<ConversationHistoryEntry> history=new ArrayList<>();
        public List<Integer> visited=new ArrayList<>();
        public List<Long> accepted=new ArrayList<>();
    }
    private final class Session {
        final State state;String raw;List<QuestionFlowItemDto> flow=List.of();
        Session(State state,String raw,Channel channel,Message message) {
            this.state=state;this.raw=raw;
            if(state==null || (state.version!=1 && state.version!=2) || state.channelId!=channel.getId() || state.userId!=message.getFrom().getId()
                    || state.chatId!=message.getChatId() || state.userId!=state.chatId || state.startMessageId<=0 || state.startedAt==null
                    || state.catalog==null || state.catalog.channelId()!=state.channelId || state.answers==null || state.visited==null
                    || state.history==null || state.accepted==null || state.accepted.size()>4096 || state.accepted.stream().anyMatch(id->id==null || id<=0)
                    || new HashSet<>(state.accepted).size()!=state.accepted.size()
                    || state.history.size()>4096 || state.history.stream().anyMatch(entry->!TelegramQuestionnaireMedia.validHistory(state,entry))
                    || state.history.stream().filter(entry->entry.attachmentPath()!=null).count()>QuestionnaireMedia.MAX_FILES)
                throw new IllegalStateException("Invalid saved Telegram questionnaire identity");
            TelegramQuestionnaireMenu.validate(state.catalog,state.nonce);
            if(state.page<0 || state.page>=TelegramQuestionnaireMenu.pages(state.catalog)) throw new IllegalStateException("Invalid Telegram menu page");
            if(state.selected!=null) validateSelected();
            else if(!state.answers.isEmpty() || !state.visited.isEmpty() || state.index!=0 || state.submissionMessageId!=null || state.submittedTicketId!=null)
                throw new IllegalStateException("Pending Telegram menu contains selected answers");
            if((state.version==1 && (state.pendingMedia!=null || state.followupMediaCount!=0)) || state.followupMediaCount<0 || state.followupMediaCount+state.history.stream().filter(e->e.attachmentPath()!=null).count()>QuestionnaireMedia.MAX_FILES
                    || (state.pendingMedia!=null && (state.selected==null || state.selected.version()!=4 || state.submittedTicketId==null
                        || !TelegramQuestionnaireMedia.validHistory(state,state.pendingMedia) || state.pendingMedia.attachmentPath()==null
                        || Long.parseLong(state.pendingMedia.providerMessageId())<=state.submissionMessageId
                        || state.accepted.contains(Long.parseLong(state.pendingMedia.providerMessageId())))))
                throw new IllegalStateException("Invalid saved Telegram follow-up media");
            if(state.index<0 || state.index>flow.size() || state.visited.stream().anyMatch(index->index==null || index<0 || index>=flow.size())
                    || (state.submissionMessageId!=null && (!complete() || !state.accepted.contains(state.submissionMessageId)))
                    || (state.submittedTicketId!=null && (state.submissionMessageId==null || state.submittedTicketId.isBlank())))
                throw new IllegalStateException("Invalid Telegram questionnaire progress");
        }
        void validateSelected() {
            var selected=state.selected;QuestionnaireScope.fromSelection(selected);
            com.example.supportbot.service.SelectedQuestionnaireOptions.validate(selected,state.catalog);
            if(selected.version()!=state.catalog.version() || selected.channelId()!=state.channelId || !state.catalog.catalogSha256().equals(selected.catalogSha256())
                    || state.catalog.choices().stream().noneMatch(choice->choice.scopeKind().equals(selected.scopeKind()) && Objects.equals(choice.businessId(),selected.businessId())
                        && choice.questionTemplateId().equals(selected.questionTemplateId()) && choice.templateSha256().equals(selected.templateSha256())))
                throw new IllegalStateException("Telegram questionnaire differs from its saved menu");
            flow=GeneralQuestionnaireFlow.from(settings.questionFlow(settings.loadSelectedQuestionnaire(selected)));
            var keys=new HashSet<String>();
            for(var question:flow) {
                keys.add(key(question));
            }
            if(!keys.containsAll(state.answers.keySet())) throw new IllegalStateException("Unexpected saved Telegram answers");
        }
        List<String> options(QuestionFlowItemDto question) {return com.example.supportbot.service.SelectedQuestionnaireOptions.options(state.selected,question,state.answers);}
        boolean complete() {return state.selected!=null && state.index>=flow.size();}
        void accept(long id) {
            if(!state.accepted.contains(id)) state.accepted.add(id);
            if(state.accepted.size()>4096) throw new IllegalStateException("Telegram questionnaire event budget exceeded");
        }
        int next(QuestionFlowItemDto question,String answer) {
            String value=valueId(question,answer);
            if(value!=null && question.getRoutes()!=null) for(var route:question.getRoutes()) {
                if(route!=null && value.equals(route.getValueId())) for(int index=state.index+1;index<flow.size();index++)
                    if(Objects.equals(flow.get(index).getId(),route.getNextQuestionId())) return index;
            }
            return state.index+1;
        }
    }
}
