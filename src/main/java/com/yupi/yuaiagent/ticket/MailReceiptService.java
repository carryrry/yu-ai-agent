package com.yupi.yuaiagent.ticket;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.yupi.yuaiagent.constant.FileConstant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

/**
 * 工单受理回执邮件。
 * ticket.mail.enabled=true 且配置了 spring.mail 时走公司 SMTP；
 * 否则把回执内容落到 tmp/mail-outbox，方便本地演示。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MailReceiptService {

    private static final String OUTBOX_DIR = FileConstant.FILE_SAVE_DIR + "/mail-outbox";

    @Value("${ticket.mail.enabled:false}")
    private boolean mailEnabled;

    @Value("${ticket.mail.from:support@example.com}")
    private String mailFrom;

    @Autowired(required = false)
    private JavaMailSender javaMailSender;

    public String sendAcceptedReceipt(SupportTicket ticket) {
        String subject = "【工单受理通知】" + ticket.getId() + " 已受理";
        String body = buildBody(ticket);

        if (mailEnabled && javaMailSender != null && StrUtil.isNotBlank(ticket.getEmail())) {
            try {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(mailFrom);
                message.setTo(ticket.getEmail());
                message.setSubject(subject);
                message.setText(body);
                javaMailSender.send(message);
                String info = "已向 " + ticket.getEmail() + " 发送受理回执邮件";
                log.info(info);
                return info;
            } catch (Exception e) {
                log.error("SMTP 发信失败，回退本地 outbox", e);
                return saveToOutbox(ticket, subject, body) + "（SMTP失败已落盘：" + e.getMessage() + "）";
            }
        }
        return saveToOutbox(ticket, subject, body, ticket.getId() + ".txt");
    }

    public String sendFollowUp(SupportTicket ticket, String content) {
        String subject = "【工单回复】" + ticket.getId();
        String body = """
                您好，

                关于您的工单 %s，客服回复如下：

                %s

                —— 人工客服
                """.formatted(ticket.getId(), content);
        if (mailEnabled && javaMailSender != null && StrUtil.isNotBlank(ticket.getEmail())) {
            try {
                SimpleMailMessage message = new SimpleMailMessage();
                message.setFrom(mailFrom);
                message.setTo(ticket.getEmail());
                message.setSubject(subject);
                message.setText(body);
                javaMailSender.send(message);
                String info = "已向 " + ticket.getEmail() + " 发送工单回复邮件";
                log.info(info);
                return info;
            } catch (Exception e) {
                log.error("SMTP 发信失败，回退本地 outbox", e);
                return saveToOutbox(ticket, subject, body, ticket.getId() + "-reply.txt") + "（SMTP失败已落盘：" + e.getMessage() + "）";
            }
        }
        return saveToOutbox(ticket, subject, body, ticket.getId() + "-reply.txt");
    }

    private String saveToOutbox(SupportTicket ticket, String subject, String body) {
        return saveToOutbox(ticket, subject, body, ticket.getId() + ".txt");
    }

    private String saveToOutbox(SupportTicket ticket, String subject, String body, String fileName) {
        FileUtil.mkdir(OUTBOX_DIR);
        String path = OUTBOX_DIR + "/" + fileName;
        String content = "To: " + ticket.getEmail() + "\n"
                + "From: " + mailFrom + "\n"
                + "Subject: " + subject + "\n\n"
                + body;
        FileUtil.writeString(content, path, StandardCharsets.UTF_8);
        String info = "邮件未启用SMTP，回执已保存到本地: " + path;
        log.info(info);
        return info;
    }

    private String buildBody(SupportTicket ticket) {
        return """
                您好，

                您的工单已受理，我们正在处理中。

                工单编号：%s
                关联会话：%s
                问题摘要：%s
                提交时间：%s
                当前状态：已受理（处理中）

                请留意后续邮件通知。如有补充信息，请回复本邮件并注明工单编号。

                —— AI 客服智能体
                """.formatted(
                ticket.getId(),
                StrUtil.blankToDefault(ticket.getChatId(), "-"),
                StrUtil.blankToDefault(ticket.getQuestion(), ticket.getDescription()),
                ticket.getCreatedAt()
        );
    }
}
