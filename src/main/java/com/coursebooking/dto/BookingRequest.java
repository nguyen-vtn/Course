package com.coursebooking.dto;

import com.coursebooking.config.AppConstants;
import com.coursebooking.enums.LoginMethod;
import com.coursebooking.enums.PaymentMethod;
import com.coursebooking.validation.ValidBookingRequest;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * DTO nhận dữ liệu từ form đặt lịch làm khóa học.
 */
@ValidBookingRequest
public class BookingRequest {

    @NotBlank(message = "Tên khóa học không được để trống.")
    @Size(max = AppConstants.MAX_COURSE_NAME_LENGTH, message = "Tên khóa học tối đa 200 ký tự.")
    private String courseName;

    @NotNull(message = "Vui lòng chọn phương thức đăng nhập khóa học.")
    private LoginMethod loginMethod = LoginMethod.COURSE_ACCOUNT;

    @Size(max = 150, message = "Email khóa học tối đa 150 ký tự.")
    private String courseEmail;

    @Size(max = 200, message = "Mật khẩu khóa học tối đa 200 ký tự.")
    private String coursePassword;

    @Size(max = 20, message = "Số điện thoại Zalo tối đa 20 ký tự.")
    private String contactZalo;

    @Size(max = 300, message = "Link Facebook tối đa 300 ký tự.")
    private String contactFbLink;

    @Size(max = AppConstants.MAX_NOTE_LENGTH, message = "Ghi chú tối đa 1000 ký tự.")
    private String customerNote;

    @NotNull(message = "Vui lòng chọn phương thức thanh toán.")
    private PaymentMethod paymentMethod = PaymentMethod.VIETQR;

    public String getCourseName() {
        return courseName;
    }

    public void setCourseName(String courseName) {
        this.courseName = courseName;
    }

    public LoginMethod getLoginMethod() {
        return loginMethod;
    }

    public void setLoginMethod(LoginMethod loginMethod) {
        this.loginMethod = loginMethod;
    }

    public String getCourseEmail() {
        return courseEmail;
    }

    public void setCourseEmail(String courseEmail) {
        this.courseEmail = courseEmail;
    }

    public String getCoursePassword() {
        return coursePassword;
    }

    public void setCoursePassword(String coursePassword) {
        this.coursePassword = coursePassword;
    }

    public String getContactZalo() {
        return contactZalo;
    }

    public void setContactZalo(String contactZalo) {
        this.contactZalo = contactZalo;
    }

    public String getContactFbLink() {
        return contactFbLink;
    }

    public void setContactFbLink(String contactFbLink) {
        this.contactFbLink = contactFbLink;
    }

    public String getCustomerNote() {
        return customerNote;
    }

    public void setCustomerNote(String customerNote) {
        this.customerNote = customerNote;
    }

    public PaymentMethod getPaymentMethod() {
        return paymentMethod;
    }

    public void setPaymentMethod(PaymentMethod paymentMethod) {
        this.paymentMethod = paymentMethod;
    }
}
