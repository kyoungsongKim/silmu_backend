package silmu.portal.checkup;

public record CheckupRecipient(String name, String birthDate, String gender, String phone,
                               String plannedCheckup, String employeeName, String relationship) {}
