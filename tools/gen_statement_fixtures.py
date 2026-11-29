"""Writes statement fixtures with independent tools (openpyxl, xlwt; LibreOffice converts to .xls)."""
import datetime
import sys

import openpyxl
import xlwt

out = sys.argv[1]


def hdfc(ws):
    ws.append(["HDFC BANK Ltd."])
    ws.append(["Statement of account"])
    ws.append([])
    ws.append(["Date", "Narration", "Chq./Ref.No.", "Value Dt", "Withdrawal Amt.", "Deposit Amt.", "Closing Balance"])
    rows = [
        (datetime.date(2026, 11, 1), "UPI-SWIGGY-SWIGGY@ICICI-ICIC0DC0099-612345678901-PAYMENT", "0000612345678901", 249.0, None, 49751.0),
        (datetime.date(2026, 11, 2), "UPI-RAMESH KUMAR-9812345678@YBL-YESB0YBLUPI-612345678902-SENT", "0000612345678902", 500.0, None, 49251.0),
        (datetime.date(2026, 11, 3), "NEFT CR-ACME0000001-ACME TECHNOLOGIES PVT LTD-SALARY NOV", "N307260001234", None, 85000.0, 134251.0),
        (datetime.date(2026, 11, 4), "NWD-412345XXXXXX1234-S1AW0123-MUMBAI", "000000412345", 2000.0, None, 132251.0),
        (datetime.date(2026, 11, 5), "POS 412345XXXXXX1234 AMAZON PAY INDIA", "000000000000", 1299.5, None, 130951.5),
    ]
    for d, n, r, w, dep, bal in rows:
        ws.append([d, n, r, d, w, dep, bal])
    for row in ws.iter_rows(min_row=5):
        row[0].number_format = "DD/MM/YY"
        row[3].number_format = "DD/MM/YY"
    ws.append([])
    ws.append(["STATEMENT SUMMARY :-"])


wb = openpyxl.Workbook()
hdfc(wb.active)
wb.active.title = "Statement"
wb.save(f"{out}/hdfc.xlsx")

# Statement on the second sheet, after a cover page.
wb = openpyxl.Workbook()
cover = wb.active
cover.title = "Cover"
cover.append(["Customer", "TEST USER"])
ws = wb.create_sheet("Transactions")
ws.append(["S No.", "Value Date", "Transaction Date", "Cheque Number", "Transaction Remarks", "Withdrawal Amount (INR )", "Deposit Amount (INR )", "Balance (INR )"])
# Formulas (numeric and text): LibreOffice stores their results when it saves, as Excel does.
ws.append([1, "05/11/2026", "04/11/2026", "-", '="UPI/612345678903/"&"Payment/netflix@icici/ICICI Bank"', "=600+49", 0, 12000])
ws.append([2, "06/11/2026", "06/11/2026", "-", "UPI/612345678904/Refund/flipkart@axis/Axis Bank", 0, 349, 12349])
wb.save(f"{out}/icici-two-sheets.xlsx")

# Many distinct strings, some non-Latin, so the .xls string table spans CONTINUE records.
wb = openpyxl.Workbook()
ws = wb.active
ws.append(["Txn Date", "Value Date", "Description", "Ref No./Cheque No.", "Debit", "Credit", "Balance"])
start = datetime.date(2026, 1, 1)
for i in range(700):
    d = start + datetime.timedelta(days=i % 300)
    name = f"UPI/DR/{612300000000 + i}/MERCHANT NUMBER {i:04d} लेनदेन ₹/YESB/m{i}@ybl/UPI"
    ws.append([d, d, name, f"REF{i:06d}", round(10 + i * 1.25, 2), None, 100000 - i])
    ws.cell(row=ws.max_row, column=1).number_format = "DD-MMM-YYYY"
    ws.cell(row=ws.max_row, column=2).number_format = "DD-MMM-YYYY"
wb.save(f"{out}/large.xlsx")

# xlwt writes a small BIFF8 file whose workbook stream sits in the OLE2 mini stream.
book = xlwt.Workbook()
sh = book.add_sheet("Sheet1")
for c, h in enumerate(["Tran Date", "CHQNO", "PARTICULARS", "DR", "CR", "BAL", "SOL"]):
    sh.write(0, c, h)
sh.write(1, 0, "09-11-2026"); sh.write(1, 2, "POS/AMAZON PAY INDIA/BANGALORE/612345678906"); sh.write(1, 3, 1299.0); sh.write(1, 5, 8593.0)
sh.write(2, 0, "10-11-2026"); sh.write(2, 2, "UPI/ZOMATO/612345678907"); sh.write(2, 3, 425.5); sh.write(2, 5, 8167.5)
sh.write(3, 0, "11-11-2026"); sh.write(3, 2, "REFUND AMAZON"); sh.write(3, 4, 199); sh.write(3, 5, 8366.5)
book.save(f"{out}/axis-xlwt.xls")
