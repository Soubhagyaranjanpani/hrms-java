package com.hrms.reimbursement.application;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Turns the claim rows into a CSV or an Excel file. Pure formatting: no database access.
 *
 * CSV: UTF-8 with a byte-order mark (so Excel shows non-English names correctly); text that starts with
 * = + - @ is prefixed with an apostrophe so a spreadsheet can never run it as a formula.
 * Excel: text goes into string cells, which are never evaluated as formulas.
 */
@Component
public class ClaimExportBuilder {

    /** One line of the report = one claim. Amounts are numbers, dates are yyyy-MM-dd text. */
    public record ExportRow(String claimRef, String employeeCode, String employeeName, String department,
                            String category, String project, String status, String submittedOn, int lineCount,
                            BigDecimal claimedAmount, BigDecimal approvedAmount,
                            String payoutMode, String payoutDate) {
    }

    private static final String[] HEADERS = {
            "Claim Ref", "Employee Code", "Employee Name", "Department", "Category", "Project", "Status",
            "Submitted On", "Lines", "Claimed Amount", "Approved Amount", "Payout Mode", "Payout Date"
    };

    public byte[] toCsv(List<ExportRow> rows) {
        StringBuilder csv = new StringBuilder("﻿");
        appendCsvLine(csv, HEADERS);
        for (ExportRow r : rows) {
            appendCsvLine(csv, new String[]{
                    r.claimRef(), r.employeeCode(), r.employeeName(), r.department(), r.category(), r.project(),
                    r.status(), r.submittedOn(), String.valueOf(r.lineCount()),
                    amount(r.claimedAmount()), amount(r.approvedAmount()), r.payoutMode(), r.payoutDate()});
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    public byte[] toXlsx(List<ExportRow> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Claims");

            Font bold = workbook.createFont();
            bold.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(bold);

            Row header = sheet.createRow(0);
            for (int i = 0; i < HEADERS.length; i++) {
                Cell cell = header.createCell(i);
                cell.setCellValue(HEADERS[i]);
                cell.setCellStyle(headerStyle);
            }

            int rowIndex = 1;
            for (ExportRow r : rows) {
                Row row = sheet.createRow(rowIndex++);
                text(row, 0, r.claimRef());
                text(row, 1, r.employeeCode());
                text(row, 2, r.employeeName());
                text(row, 3, r.department());
                text(row, 4, r.category());
                text(row, 5, r.project());
                text(row, 6, r.status());
                text(row, 7, r.submittedOn());
                row.createCell(8).setCellValue(r.lineCount());
                number(row, 9, r.claimedAmount());
                number(row, 10, r.approvedAmount());
                text(row, 11, r.payoutMode());
                text(row, 12, r.payoutDate());
            }
            for (int i = 0; i < HEADERS.length; i++) {
                sheet.setColumnWidth(i, i == 2 || i == 3 || i == 5 ? 6000 : 4200);
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private static void text(Row row, int column, String value) {
        row.createCell(column).setCellValue(value == null ? "" : value);
    }

    private static void number(Row row, int column, BigDecimal value) {
        Cell cell = row.createCell(column);
        if (value != null) cell.setCellValue(value.doubleValue());
    }

    private static String amount(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    private static void appendCsvLine(StringBuilder csv, String[] cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) csv.append(',');
            csv.append(csvCell(cells[i]));
        }
        csv.append("\r\n");
    }

    private static String csvCell(String value) {
        if (value == null || value.isEmpty()) return "";
        String safe = value;
        char first = safe.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            safe = "'" + safe;
        }
        if (safe.contains(",") || safe.contains("\"") || safe.contains("\n") || safe.contains("\r")) {
            return "\"" + safe.replace("\"", "\"\"") + "\"";
        }
        return safe;
    }
}