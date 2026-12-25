package com.coursebooking.service;

import com.coursebooking.config.AppProperties;
import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử dựng MimeMessage UTF-8 với tên hiển thị "CourseBook" mà không kết nối SMTP thật.
 */
class EmailServiceTest {

    @Test
    void sendPasswordResetOtpUsesCourseBookSenderNameAndUtf8() throws Exception {
        final MimeMessage[] captured = new MimeMessage[1];
        JavaMailSenderImpl fakeSender = new JavaMailSenderImpl() {
            @Override
            public void send(MimeMessage mimeMessage) {
                captured[0] = mimeMessage;
            }
        };

        StaticListableBeanFactory beanFactory = new StaticListableBeanFactory();
        beanFactory.addBean("javaMailSender", fakeSender);
        ObjectProvider<JavaMailSender> provider = beanFactory.getBeanProvider(JavaMailSender.class);

        AppProperties props = new AppProperties();
        props.getMail().setEnabled(true);
        props.getMail().setFrom("admin@coursebook.local");

        EmailService emailService = new EmailService(provider, props, "fallback@gmail.com");
        emailService.sendPasswordResetOtp("khach.hang@gmail.com", "Nguyễn Văn A", "654321", 10);

        assertThat(captured[0]).isNotNull();
        Address[] from = captured[0].getFrom();
        assertThat(from).hasSize(1);
        InternetAddress sender = (InternetAddress) from[0];
        assertThat(sender.getAddress()).isEqualTo("admin@coursebook.local");
        assertThat(sender.getPersonal()).isEqualTo("CourseBook");

        Address[] recipients = captured[0].getRecipients(Message.RecipientType.TO);
        assertThat(recipients).hasSize(1);
        assertThat(((InternetAddress) recipients[0]).getAddress()).isEqualTo("khach.hang@gmail.com");
        assertThat(captured[0].getSubject()).contains("CourseBook");
        assertThat(captured[0].getContent().toString()).contains("654321").contains("Nguyễn Văn A");
    }
}
