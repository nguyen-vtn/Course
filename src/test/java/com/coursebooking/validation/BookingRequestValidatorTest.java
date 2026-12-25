package com.coursebooking.validation;

import com.coursebooking.dto.BookingRequest;
import com.coursebooking.enums.LoginMethod;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kiểm thử Custom Validator 2 hướng cho BookingRequest:
 * - COURSE_ACCOUNT: @gmail.com hoặc @fpt.edu.vn + mật khẩu không rỗng.
 * - GOOGLE_ACCOUNT: bắt buộc @gmail.com + mật khẩu không rỗng + >= 1 kênh Zalo/Facebook lấy mã 2FA.
 */
class BookingRequestValidatorTest {

    private static Validator validator;

    @BeforeAll
    static void setup() {
        validator = Validation.buildDefaultValidatorFactory().getValidator();
    }

    @Test
    void courseAccountAcceptsGmailAndFptEduWithAnyPasswordCharacters() {
        BookingRequest req = new BookingRequest();
        req.setCourseName("SWP391 Mastery");
        req.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        req.setCourseEmail("student.fpt@fpt.edu.vn");
        req.setCoursePassword("simple or weird chars ~!@#");

        Set<ConstraintViolation<BookingRequest>> violations = validator.validate(req);
        assertThat(violations).isEmpty();
    }

    @Test
    void courseAccountRejectsUnsupportedDomainAndBlankPassword() {
        BookingRequest req = new BookingRequest();
        req.setCourseName("Coursera Java");
        req.setLoginMethod(LoginMethod.COURSE_ACCOUNT);
        req.setCourseEmail("student@yahoo.com");
        req.setCoursePassword("   ");

        Set<ConstraintViolation<BookingRequest>> violations = validator.validate(req);
        assertThat(violations)
                .extracting(v -> v.getPropertyPath().toString())
                .contains("courseEmail", "coursePassword");
    }

    @Test
    void googleAccountRequiresGmailPasswordAndAtLeastOneContact() {
        BookingRequest missingAll = new BookingRequest();
        missingAll.setCourseName("Google Cloud Skills");
        missingAll.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);

        assertThat(validator.validate(missingAll))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("courseEmail", "coursePassword", "contactZalo", "contactFbLink");

        // Không chấp nhận @fpt.edu.vn cho phương thức GOOGLE_ACCOUNT
        BookingRequest nonGmail = new BookingRequest();
        nonGmail.setCourseName("Google Cloud Skills");
        nonGmail.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);
        nonGmail.setCourseEmail("student@fpt.edu.vn");
        nonGmail.setCoursePassword("GooglePass@123");
        nonGmail.setContactZalo("0912345678");

        assertThat(validator.validate(nonGmail))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("courseEmail");

        // Hợp lệ khi đủ @gmail.com + mật khẩu + Zalo 10 số
        BookingRequest validGoogle = new BookingRequest();
        validGoogle.setCourseName("Google Cloud Skills");
        validGoogle.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);
        validGoogle.setCourseEmail("learner@gmail.com");
        validGoogle.setCoursePassword("GooglePass!99");
        validGoogle.setContactZalo("0912345678");
        assertThat(validator.validate(validGoogle)).isEmpty();

        // Từ chối Zalo sai định dạng và Facebook XSS URL
        BookingRequest invalidContacts = new BookingRequest();
        invalidContacts.setCourseName("Google Cloud Skills");
        invalidContacts.setLoginMethod(LoginMethod.GOOGLE_ACCOUNT);
        invalidContacts.setCourseEmail("learner@gmail.com");
        invalidContacts.setCoursePassword("GooglePass!99");
        invalidContacts.setContactZalo("12345");
        invalidContacts.setContactFbLink("javascript:alert(1)");

        assertThat(validator.validate(invalidContacts))
                .extracting(v -> v.getPropertyPath().toString())
                .contains("contactZalo", "contactFbLink");
    }
}
