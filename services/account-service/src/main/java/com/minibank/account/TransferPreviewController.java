package com.minibank.account;
import java.util.UUID;
import java.math.BigDecimal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/accounts/transfer-preview")
public class TransferPreviewController {
 private final AccountService accounts;private final AccountRepository repository;
 public TransferPreviewController(AccountService accounts,AccountRepository repository){this.accounts=accounts;this.repository=repository;}
 public record Input(@NotNull UUID sourceAccountId,@NotNull UUID destinationAccountId,@NotNull @DecimalMin("0.01") @Digits(integer=17,fraction=2) BigDecimal amount,@NotNull @Pattern(regexp="AZN") String currency) {}
 public record Preview(UUID sourceAccountId,UUID destinationAccountId,@com.fasterxml.jackson.annotation.JsonFormat(shape=com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) BigDecimal amount,String currency,boolean sufficientFunds,String status) {}
 @PostMapping @PreAuthorize("hasRole('CUSTOMER') and hasAuthority('PERM_transfers:create') and hasAuthority('SCOPE_transfers:create')")
 public Preview preview(@Valid @RequestBody Input input,@AuthenticationPrincipal Jwt user){
  if(input.sourceAccountId().equals(input.destinationAccountId()))throw new AccountProblem(400,"INVALID_ACCOUNTS","Accounts must differ");
  var source=accounts.get(input.sourceAccountId(),user);var destination=repository.findById(input.destinationAccountId()).orElseThrow(AccountProblem::missing);
  if(source.status()!=AccountStatus.ACTIVE||destination.getStatus()!=AccountStatus.ACTIVE)throw new AccountProblem(409,"ACCOUNT_INACTIVE","Accounts must be active");
  if(!"AZN".equals(source.currency())||!"AZN".equals(destination.getCurrency()))throw new AccountProblem(422,"UNSUPPORTED_CURRENCY","Only AZN is supported");
  return new Preview(source.id(),destination.getId(),input.amount(),"AZN",source.balance().compareTo(input.amount())>=0,"ADVISORY_ONLY");
 }
 public record RecipientInput(@NotBlank @Size(max=64) String identifier) {}
 public record Recipient(UUID accountId,String maskedAccountNumber,String currency) {}
 @PostMapping("/recipient") @PreAuthorize("hasRole('CUSTOMER') and hasAuthority('PERM_transfers:create') and hasAuthority('SCOPE_transfers:create')")
 public Recipient recipient(@Valid @RequestBody RecipientInput input){
  String identifier=input.identifier().strip();Account account;
  try { account=repository.findById(UUID.fromString(identifier)).orElseThrow(AccountProblem::missing); }
  catch(IllegalArgumentException invalidUuid) { account=repository.findByAccountNumber(identifier).orElseThrow(AccountProblem::missing); }
  if(account.getStatus()!=AccountStatus.ACTIVE||!"AZN".equals(account.getCurrency()))throw AccountProblem.missing();
  // No customer names or other customer data are authorized for this lookup.
  String number=account.getAccountNumber();
  return new Recipient(account.getId(),"**** "+number.substring(Math.max(0,number.length()-4)),account.getCurrency());
 }
}
