package com.smartsaver.android.features.accounts

import com.smartsaver.core.model.PlatformId
import kotlinx.serialization.json.JsonPrimitive

data class StoreQuickLoginSpec(
    val platformId: PlatformId,
    val loginUrl: String,
    val otpLength: Int,
    val prepareTimeoutMs: Long = 24_000L,
    val otpScreenTimeoutMs: Long = 18_000L,
    val verifyTimeoutMs: Long = 20_000L,
    val blockedSchemes: Set<String> = setOf("intent", "android-app", "truecallersdk"),
)

object StoreLoginScripts {
    const val BRIDGE_NAME = "SmartSaverLoginBridge"

    fun specFor(platformId: PlatformId): StoreQuickLoginSpec? = when (platformId) {
        PlatformId.INSTAMART -> StoreQuickLoginSpec(
            platformId = PlatformId.INSTAMART,
            loginUrl = "https://www.swiggy.com/instamart",
            otpLength = 6,
            prepareTimeoutMs = 25_000L,
            otpScreenTimeoutMs = 18_000L,
            verifyTimeoutMs = 22_000L,
            blockedSchemes = setOf("intent", "android-app", "swiggy", "instamart", "truecallersdk"),
        )
        PlatformId.BLINKIT -> StoreQuickLoginSpec(
            platformId = PlatformId.BLINKIT,
            loginUrl = "https://blinkit.com/",
            otpLength = 4,
            prepareTimeoutMs = 22_000L,
            otpScreenTimeoutMs = 16_000L,
            verifyTimeoutMs = 20_000L,
            blockedSchemes = setOf("intent", "android-app", "blinkit", "grofers", "truecallersdk"),
        )
        PlatformId.ZEPTO -> StoreQuickLoginSpec(
            platformId = PlatformId.ZEPTO,
            loginUrl = "https://www.zepto.com/",
            otpLength = 6,
            prepareTimeoutMs = 24_000L,
            otpScreenTimeoutMs = 18_000L,
            verifyTimeoutMs = 20_000L,
            blockedSchemes = setOf("intent", "android-app", "zepto", "truecallersdk"),
        )
        PlatformId.BBNOW -> StoreQuickLoginSpec(
            platformId = PlatformId.BBNOW,
            loginUrl = "https://www.bigbasket.com/",
            otpLength = 6,
            prepareTimeoutMs = 35_000L,
            otpScreenTimeoutMs = 24_000L,
            verifyTimeoutMs = 26_000L,
            blockedSchemes = setOf("intent", "android-app", "bigbasket", "bbnow", "truecallersdk"),
        )
        else -> null
    }

    fun probeAndPrepareJs(platformId: PlatformId): String = when (platformId) {
        PlatformId.INSTAMART -> instamartPrepareJs()
        PlatformId.BLINKIT -> blinkitPrepareJs()
        PlatformId.ZEPTO -> zeptoPrepareJs()
        PlatformId.BBNOW -> bbNowPrepareJs()
        else -> "('UNSUPPORTED')"
    }

    fun submitPhoneJs(platformId: PlatformId, phone10: String): String {
        val cleanPhone = phone10.filter(Char::isDigit).takeLast(10)
        val phoneLiteral = quoteJs(cleanPhone)
        return when (platformId) {
            PlatformId.INSTAMART -> instamartSubmitPhoneJs(phoneLiteral)
            PlatformId.BLINKIT -> blinkitSubmitPhoneJs(phoneLiteral)
            PlatformId.ZEPTO -> zeptoSubmitPhoneJs(phoneLiteral)
            PlatformId.BBNOW -> bbNowSubmitPhoneJs(phoneLiteral)
            else -> "('UNSUPPORTED')"
        }
    }

    fun probeOtpScreenJs(platformId: PlatformId): String = when (platformId) {
        PlatformId.INSTAMART -> instamartProbeOtpScreenJs()
        PlatformId.BLINKIT -> blinkitProbeOtpScreenJs()
        PlatformId.ZEPTO -> zeptoProbeOtpScreenJs()
        PlatformId.BBNOW -> bbNowProbeOtpScreenJs()
        else -> "('UNSUPPORTED')"
    }

    fun submitOtpJs(platformId: PlatformId, otpDigits: String): String {
        val cleanOtp = otpDigits.filter(Char::isDigit)
        val otpLiteral = quoteJs(cleanOtp)
        return when (platformId) {
            PlatformId.INSTAMART -> instamartSubmitOtpJs(otpLiteral)
            PlatformId.BLINKIT -> blinkitSubmitOtpJs(otpLiteral)
            PlatformId.ZEPTO -> zeptoSubmitOtpJs(otpLiteral)
            PlatformId.BBNOW -> bbNowSubmitOtpJs(otpLiteral)
            else -> "('UNSUPPORTED')"
        }
    }

    fun probeVerifyOtpJs(platformId: PlatformId): String = when (platformId) {
        PlatformId.INSTAMART -> instamartProbeVerifyJs()
        PlatformId.BLINKIT -> blinkitProbeVerifyJs()
        PlatformId.ZEPTO -> zeptoProbeVerifyJs()
        PlatformId.BBNOW -> bbNowProbeVerifyJs()
        else -> "('UNSUPPORTED')"
    }

    internal fun quoteJs(raw: String): String =
        JsonPrimitive(raw).toString()
            .replace("<", "\\u003c")
            .replace(">", "\\u003e")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")

    private const val SHARED_HELPERS = """
        function isVisible(el) {
          if (!el) return false;
          var style = window.getComputedStyle(el);
          if (!style || style.display === 'none' || style.visibility === 'hidden' || style.opacity === '0') {
            return false;
          }
          var rect = el.getBoundingClientRect();
          return rect && rect.width > 0 && rect.height > 0;
        }
        // Allows opacity:0 overlay inputs (e.g. Zepto's hidden OTP input covering visual digit boxes).
        function isInputAccessible(el) {
          if (!el) return false;
          var style = window.getComputedStyle(el);
          if (!style || style.display === 'none' || style.visibility === 'hidden') {
            return false;
          }
          var rect = el.getBoundingClientRect();
          return rect && rect.width > 0 && rect.height > 0;
        }
        function firstVisible(selector) {
          var list = document.querySelectorAll(selector);
          for (var i = 0; i < list.length; i++) {
            if (isVisible(list[i])) return list[i];
          }
          return null;
        }
        function firstAccessibleInput(selector) {
          var list = document.querySelectorAll(selector);
          for (var i = 0; i < list.length; i++) {
            if (isInputAccessible(list[i])) return list[i];
          }
          return null;
        }
        function allAccessibleInputs(selector) {
          var list = document.querySelectorAll(selector);
          var out = [];
          for (var i = 0; i < list.length; i++) {
            if (isInputAccessible(list[i])) out.push(list[i]);
          }
          return out;
        }
        function allVisible(selector) {
          var list = document.querySelectorAll(selector);
          var out = [];
          for (var i = 0; i < list.length; i++) {
            if (isVisible(list[i])) out.push(list[i]);
          }
          return out;
        }
        function setNativeValue(input, val) {
          var proto = Object.getPrototypeOf(input);
          var desc = Object.getOwnPropertyDescriptor(proto, 'value')
            || Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
          input.focus();
          if (desc && desc.set) {
            desc.set.call(input, val);
          } else {
            input.value = val;
          }
          input.dispatchEvent(new Event('input', { bubbles: true }));
          input.dispatchEvent(new Event('change', { bubbles: true }));
        }
        function pointerClick(el) {
          if (!el) return;
          try { el.focus(); } catch (e) {}
          try {
            el.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
            el.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
          } catch (e) {}
          el.click();
        }
        function findVisibleButtonByText(needleUpper) {
          var btns = document.querySelectorAll('button, [role="button"]');
          for (var i = 0; i < btns.length; i++) {
            var b = btns[i];
            if (!isVisible(b)) continue;
            var txt = (b.innerText || b.textContent || '').trim().toUpperCase();
            if (txt.indexOf(needleUpper) !== -1) return b;
          }
          return null;
        }
        function emitBridge(eventName, detail) {
          try {
            if (window.$BRIDGE_NAME && window.$BRIDGE_NAME.postMessage) {
              window.$BRIDGE_NAME.postMessage(JSON.stringify({ event: eventName, detail: detail || '' }));
            }
          } catch (e) {}
        }
    """

    // ---- Instamart ----

    private fun instamartPrepareJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var retryBtn = firstVisible('button[aria-label="Retry"]');
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
            if (retryBtn || bodyText.indexOf('Something went wrong!') !== -1) {
              emitBridge('bot_blocked', 'instamart');
              return 'BOT_BLOCKED';
            }
            var phoneInput = firstAccessibleInput('[data-testid="input-field-tel-national"]');
            if (phoneInput) {
              emitBridge('phone_screen', 'instamart');
              return 'PHONE_SCREEN';
            }
            var u = window.___INITIAL_STATE___ && window.___INITIAL_STATE___.user;
            if (u && Number(u.customer_id) > 0 && String(u.mobile || '').replace(/\D/g, '').length >= 10) {
              emitBridge('already_signed_in', 'instamart');
              return 'ALREADY_SIGNED_IN';
            }
            var now = Date.now();
            var modalLoginBtn = firstVisible('[data-testid="login-button"]');
            if (modalLoginBtn) {
              if (!window.__ssImLoginClickAt || (now - window.__ssImLoginClickAt) > 3500) {
                window.__ssImLoginClickAt = now;
                pointerClick(modalLoginBtn);
                return 'CLICKED_LOGIN';
              }
              return 'PENDING';
            }
            var score = 0;
            var accountBtn = firstVisible('[data-testid="user-account-icon"]');
            if (accountBtn) score++;
            if (firstVisible('[data-testid="search-container"]')) score++;
            if (firstVisible('[data-testid="address-bar"]')) score++;
            if (bodyText.toLowerCase().indexOf('delivery') !== -1) score++;
            if (score >= 2 && accountBtn) {
              if (!window.__ssImLoginClickAt || (now - window.__ssImLoginClickAt) > 3500) {
                window.__ssImLoginClickAt = now;
                pointerClick(accountBtn);
                return 'CLICKED_LOGIN';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun instamartSubmitPhoneJs(phoneLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var input = firstVisible('[data-testid="input-field-tel-national"]');
            if (!input) return 'NO_INPUT';
            setNativeValue(input, $phoneLiteral);
            var btn = findVisibleButtonByText('CONTINUE');
            if (!btn) return 'NO_BUTTON';
            if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            pointerClick(btn);
            emitBridge('phone_submitted', 'instamart');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'submit_failed');
          }
        })();
    """.trimIndent()

    private fun instamartProbeOtpScreenJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var otpInput = firstAccessibleInput('#otp') || firstAccessibleInput('input[autocomplete="one-time-code"]');
            var verifyBtn = firstVisible('button[aria-label="click to verify otp"]');
            if (otpInput || verifyBtn) {
              emitBridge('otp_screen', 'instamart');
              return 'OTP_SCREEN';
            }
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText.toUpperCase() : '';
            if (bodyText.indexOf('INVALID PHONE') !== -1 || bodyText.indexOf('VALID MOBILE') !== -1) {
              return 'ERROR:Please enter a valid 10-digit mobile number.';
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun instamartSubmitOtpJs(otpLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var otpInput = firstAccessibleInput('#otp') || firstAccessibleInput('input[autocomplete="one-time-code"]');
            if (!otpInput) return 'NO_INPUT';
            otpInput.focus();
            try {
              var ev = new InputEvent('beforeinput', { bubbles: true, cancelable: true, data: $otpLiteral, inputType: 'insertFromPaste' });
              otpInput.dispatchEvent(ev);
            } catch (e) {}
            setNativeValue(otpInput, $otpLiteral);
            var verifyBtn = firstVisible('button[aria-label="click to verify otp"]') || findVisibleButtonByText('VERIFY');
            if (!verifyBtn) return 'NO_BUTTON';
            if (verifyBtn.disabled || verifyBtn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            pointerClick(verifyBtn);
            emitBridge('otp_submitted', 'instamart');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'otp_submit_failed');
          }
        })();
    """.trimIndent()

    private fun instamartProbeVerifyJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var href = String(window.location.href || '').toLowerCase();
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
            var upperBody = bodyText.toUpperCase();
            if (href.indexOf('login-limit-exceeds') !== -1 || upperBody.indexOf('LOGIN LIMIT REACHED') !== -1) {
              emitBridge('device_limit', 'instamart');
              return 'DEVICE_LIMIT';
            }
            var otpLabel = document.querySelector('label[for="otp"]');
            var labelText = otpLabel ? (otpLabel.innerText || otpLabel.textContent || '').toUpperCase() : '';
            if (labelText.indexOf('INVALID') !== -1 || labelText.indexOf('TRY AGAIN') !== -1) {
              return 'INVALID_OTP';
            }
            if (upperBody.indexOf('INVALID OTP') !== -1 || upperBody.indexOf('INCORRECT OTP') !== -1) {
              return 'INVALID_OTP';
            }
            var otpStillVisible = firstAccessibleInput('#otp') || firstAccessibleInput('input[autocomplete="one-time-code"]') || firstVisible('button[aria-label="click to verify otp"]');
            if (!otpStillVisible) {
              var u = window.___INITIAL_STATE___ && window.___INITIAL_STATE___.user;
              if (u && Number(u.customer_id) > 0) {
                emitBridge('verified', 'instamart');
                return 'VERIFIED';
              }
              var score = 0;
              if (firstVisible('[data-testid="user-account-icon"]')) score++;
              if (firstVisible('[data-testid="search-container"]')) score++;
              if (firstVisible('[data-testid="address-bar"]')) score++;
              if (bodyText.toLowerCase().indexOf('delivery') !== -1) score++;
              if (score >= 3) {
                emitBridge('verified', 'instamart');
                return 'VERIFIED';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    // ---- Blinkit ----

    private fun blinkitPrepareJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var continueWeb = findVisibleButtonByText('CONTINUE ON WEB') || findVisibleButtonByText('CONTINUE WITH WEB');
            if (continueWeb) {
              continueWeb.click();
            }
            var phoneInput = firstVisible('input[data-test-id="phone-no-text-box"]');
            if (phoneInput) {
              emitBridge('phone_screen', 'blinkit');
              return 'PHONE_SCREEN';
            }
            try {
              var rawUser = window.localStorage.getItem('user');
              var rawAuth = window.localStorage.getItem('auth');
              var authKey = window.localStorage.getItem('authKey') || '';
              var accessToken = '';
              if (rawAuth) {
                var authObj = JSON.parse(rawAuth);
                accessToken = (authObj && authObj.accessToken) ? String(authObj.accessToken).trim() : '';
              }
              if (rawUser && authKey.length > 0 && accessToken.length > 0) {
                var parsed = JSON.parse(rawUser);
                if (parsed && Number(parsed.id) > 0 && String(parsed.phone || '').replace(/\D/g, '').length >= 10) {
                  emitBridge('already_signed_in', 'blinkit');
                  return 'ALREADY_SIGNED_IN';
                }
              }
            } catch (e) {}
            var profileBtn = firstVisible('[class^="ProfileButton_"]')
              || firstVisible('[class*="Profile"]')
              || findVisibleButtonByText('LOGIN');
            var hasHome = profileBtn
              || firstVisible('[class^="SearchBar_"]')
              || ((document.body && document.body.innerText) ? document.body.innerText.indexOf('Delivery in') !== -1 : false);
            if (hasHome && profileBtn) {
              var now = Date.now();
              if (!window.__ssBlkLoginClickAt || (now - window.__ssBlkLoginClickAt) > 3500) {
                window.__ssBlkLoginClickAt = now;
                profileBtn.click();
                return 'CLICKED_LOGIN';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun blinkitSubmitPhoneJs(phoneLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var input = firstVisible('input[data-test-id="phone-no-text-box"]');
            if (!input) return 'NO_INPUT';
            setNativeValue(input, $phoneLiteral);
            var btn = findVisibleButtonByText('CONTINUE');
            if (!btn) return 'NO_BUTTON';
            if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            // Single native click only so React triggers exactly one OTP request.
            btn.click();
            emitBridge('phone_submitted', 'blinkit');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'submit_failed');
          }
        })();
    """.trimIndent()

    private fun blinkitProbeOtpScreenJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var otpForm = firstVisible('form.otp-input-form');
            var otpBoxes = allVisible('input[data-test-id="otp-text-box"]');
            if (otpForm || otpBoxes.length >= 4) {
              emitBridge('otp_screen', 'blinkit');
              return 'OTP_SCREEN';
            }
            var err = firstVisible('[data-test-id="modal-error"]');
            if (err && (err.innerText || '').trim().length > 0) {
              return 'ERROR:' + err.innerText.trim();
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun blinkitSubmitOtpJs(otpLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var otpBoxes = allVisible('input[data-test-id="otp-text-box"]');
            var digits = String($otpLiteral);
            if (otpBoxes.length < digits.length) {
              try {
                var rawUser = window.localStorage.getItem('user');
                var rawAuth = window.localStorage.getItem('auth');
                var authKey = window.localStorage.getItem('authKey') || '';
                var accessToken = '';
                if (rawAuth) {
                  var authObj = JSON.parse(rawAuth);
                  accessToken = (authObj && authObj.accessToken) ? String(authObj.accessToken).trim() : '';
                }
                if (rawUser && authKey.length > 0 && accessToken.length > 0) {
                  var parsed = JSON.parse(rawUser);
                  if (parsed && Number(parsed.id) > 0) {
                    emitBridge('already_signed_in', 'blinkit');
                    return 'ALREADY_SIGNED_IN';
                  }
                }
              } catch (e) {}
              return 'NO_INPUT';
            }
            for (var i = 0; i < digits.length; i++) {
              setNativeValue(otpBoxes[i], digits.charAt(i));
            }
            var verifyBtn = findVisibleButtonByText('VERIFY');
            if (verifyBtn && !verifyBtn.disabled) {
              verifyBtn.click();
            }
            emitBridge('otp_submitted', 'blinkit');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'otp_submit_failed');
          }
        })();
    """.trimIndent()

    private fun blinkitProbeVerifyJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            // Check real session state before modal-error so a stale/duplicate verify response
            // never overrides a successful sign-in with INVALID_OTP.
            try {
              var rawUser = window.localStorage.getItem('user');
              var rawAuth = window.localStorage.getItem('auth');
              var authKey = window.localStorage.getItem('authKey') || '';
              var accessToken = '';
              if (rawAuth) {
                var authObj = JSON.parse(rawAuth);
                accessToken = (authObj && authObj.accessToken) ? String(authObj.accessToken).trim() : '';
              }
              if (rawUser && authKey.length > 0 && accessToken.length > 0) {
                var parsed = JSON.parse(rawUser);
                if (parsed && Number(parsed.id) > 0) {
                  emitBridge('verified', 'blinkit');
                  return 'VERIFIED';
                }
              }
            } catch (e) {}
            var err = firstVisible('[data-test-id="modal-error"]');
            if (err) {
              var errText = (err.innerText || err.textContent || '').toLowerCase();
              if (errText.indexOf('verification failed') !== -1 || errText.indexOf('invalid') !== -1 || errText.indexOf('incorrect') !== -1) {
                return 'INVALID_OTP';
              }
            }
            var otpForm = firstVisible('form.otp-input-form');
            var otpBoxes = allVisible('input[data-test-id="otp-text-box"]');
            if (!otpForm && otpBoxes.length === 0) {
              emitBridge('verified', 'blinkit');
              return 'VERIFIED';
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    // ---- Zepto ----

    private fun zeptoPrepareJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var phoneInput = firstVisible('input[type="tel"][inputmode="numeric"]')
              || firstVisible('input[placeholder="Enter Phone Number"]')
              || firstVisible('input[placeholder*="Phone"]');
            if (phoneInput) {
              emitBridge('phone_screen', 'zepto');
              return 'PHONE_SCREEN';
            }
            try {
              var hasAuthCookie = /(?:^|;\s*)isAuth=true(?:;|$)/i.test(document.cookie || '');
              var rawUser = window.localStorage.getItem('user');
              if (hasAuthCookie && rawUser) {
                var parsed = JSON.parse(rawUser);
                var st = parsed && parsed.state ? parsed.state : parsed;
                if (st && st.isAuth === true && st.user && st.user.id && String(st.user.mobileNumber || '').replace(/\D/g, '').length >= 10) {
                  emitBridge('already_signed_in', 'zepto');
                  return 'ALREADY_SIGNED_IN';
                }
              }
            } catch (e) {}
            var score = 0;
            var loginBtn = firstVisible('button[aria-label="login"]') || findVisibleButtonByText('LOGIN');
            if (loginBtn) score++;
            if (firstVisible('button[aria-label="Select Location"]')) score++;
            if (firstVisible('input[placeholder*="Search"]')) score++;
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
            if (bodyText.indexOf('Home') !== -1) score++;
            if (score >= 2 && loginBtn) {
              var now = Date.now();
              if (!window.__ssZptLoginClickAt || (now - window.__ssZptLoginClickAt) > 3500) {
                window.__ssZptLoginClickAt = now;
                pointerClick(loginBtn);
                return 'CLICKED_LOGIN';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun zeptoSubmitPhoneJs(phoneLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var input = firstVisible('input[type="tel"][inputmode="numeric"]')
              || firstVisible('input[placeholder="Enter Phone Number"]')
              || firstVisible('input[placeholder*="Phone"]');
            if (!input) return 'NO_INPUT';
            setNativeValue(input, $phoneLiteral);
            var btn = findVisibleButtonByText('CONTINUE');
            if (!btn) return 'NO_BUTTON';
            if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            btn.click();
            emitBridge('phone_submitted', 'zepto');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'submit_failed');
          }
        })();
    """.trimIndent()

    private fun zeptoProbeOtpScreenJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var singleOtp = firstAccessibleInput('input[autocomplete="one-time-code"][aria-label="OTP"]')
              || firstAccessibleInput('input[autocomplete="one-time-code"]');
            if (singleOtp) {
              emitBridge('otp_screen', 'zepto');
              return 'OTP_SCREEN';
            }
            var numInputs = allAccessibleInputs('input[inputmode="numeric"]');
            if (numInputs.length >= 6) {
              emitBridge('otp_screen', 'zepto');
              return 'OTP_SCREEN';
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun zeptoSubmitOtpJs(otpLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var digits = String($otpLiteral);
            var singleOtp = firstAccessibleInput('input[autocomplete="one-time-code"][aria-label="OTP"]')
              || firstAccessibleInput('input[autocomplete="one-time-code"]');
            if (singleOtp) {
              setNativeValue(singleOtp, digits);
            } else {
              var numInputs = allAccessibleInputs('input[inputmode="numeric"]');
              if (numInputs.length < digits.length) return 'NO_INPUT';
              for (var i = 0; i < digits.length; i++) {
                setNativeValue(numInputs[i], digits.charAt(i));
              }
            }
            var verifyBtn = findVisibleButtonByText('VERIFY') || findVisibleButtonByText('CONTINUE');
            if (verifyBtn && !verifyBtn.disabled) {
              verifyBtn.click();
            }
            emitBridge('otp_submitted', 'zepto');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'otp_submit_failed');
          }
        })();
    """.trimIndent()

    private fun zeptoProbeVerifyJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
            if (bodyText.indexOf('Failed to verify OTP') !== -1 || bodyText.toUpperCase().indexOf('INVALID OTP') !== -1) {
              return 'INVALID_OTP';
            }
            try {
              var rawUser = window.localStorage.getItem('user');
              if (rawUser) {
                var parsed = JSON.parse(rawUser);
                var st = parsed && parsed.state ? parsed.state : parsed;
                if (st && st.isAuth === true && st.user && st.user.id) {
                  emitBridge('verified', 'zepto');
                  return 'VERIFIED';
                }
              }
            } catch (e) {}
            var singleOtp = firstAccessibleInput('input[autocomplete="one-time-code"]');
            var numInputs = allAccessibleInputs('input[inputmode="numeric"]');
            if (!singleOtp && numInputs.length < 6) {
              var loginBtn = firstVisible('button[aria-label="login"]');
              if (!loginBtn && (firstVisible('button[aria-label="Select Location"]') || firstVisible('input[placeholder*="Search"]'))) {
                emitBridge('verified', 'zepto');
                return 'VERIFIED';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    // ---- BB Now (BigBasket) ----

    private fun bbNowPrepareJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var dismissApp = findVisibleButtonByText('CONTINUE WITH WEB')
              || findVisibleButtonByText('CONTINUE ON WEB');
            if (dismissApp) {
              dismissApp.click();
            }
            var phoneInput = firstVisible('#input_mob_no')
              || firstVisible('#input_mobile_num')
              || firstVisible('input[name="mobmail"]')
              || firstVisible('#login_signup_popup input[type="tel"]');
            if (phoneInput) {
              emitBridge('phone_screen', 'bbnow');
              return 'PHONE_SCREEN';
            }
            var score = 0;
            var profileBtn = firstVisible('[data-testid="user_profile"]')
              || findVisibleButtonByText('LOGIN/ SIGN UP')
              || findVisibleButtonByText('LOGIN');
            if (profileBtn) score++;
            if (firstVisible('input[placeholder*="Search"]')) score++;
            var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
            if (bodyText.indexOf('Selected Location') !== -1) score++;
            if (bodyText.indexOf('Home') !== -1) score++;
            if (bodyText.indexOf('Categories') !== -1) score++;
            if (score >= 3 && profileBtn) {
              var now = Date.now();
              if (!window.__ssBbLoginClickAt || (now - window.__ssBbLoginClickAt) > 4000) {
                window.__ssBbLoginClickAt = now;
                pointerClick(profileBtn);
                return 'CLICKED_LOGIN';
              }
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun bbNowSubmitPhoneJs(phoneLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var dismissApp = findVisibleButtonByText('CONTINUE WITH WEB')
              || findVisibleButtonByText('CONTINUE ON WEB');
            if (dismissApp) {
              dismissApp.click();
              return 'DISMISSING_MODAL';
            }
            var realInput = firstAccessibleInput('#input_mob_no');
            if (!realInput) {
              // BigBasket renders a facade input (#input_mobile_num, tabindex=-1) with no onChange handler;
              // clicking it swaps in the real editable #input_mob_no input.
              var facade = firstAccessibleInput('#input_mobile_num');
              if (facade) {
                facade.click();
                return 'ACTIVATING_INPUT';
              }
            }
            var input = realInput
              || firstAccessibleInput('input[name="mobmail"]')
              || firstAccessibleInput('#login_signup_popup input[type="tel"]')
              || firstAccessibleInput('input[type="tel"]');
            if (!input) return 'NO_INPUT';
            if (input.value !== String($phoneLiteral)) {
              setNativeValue(input, $phoneLiteral);
            }
            var btn = firstVisible('#continue_button_btn') || findVisibleButtonByText('CONTINUE');
            if (!btn) return 'NO_BUTTON';
            if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            // BigBasket's sendOtp() calls grecaptcha.enterprise.execute() synchronously without guarding;
            // clicking before reCAPTCHA finishes loading throws TypeError and silently drops the OTP request.
            var hasRecaptchaReady = !!(
              window.grecaptcha &&
              window.grecaptcha.enterprise &&
              typeof window.grecaptcha.enterprise.execute === 'function'
            );
            var hasRecaptchaExpected = !!document.querySelector('script[src*="recaptcha"]')
              || !!document.querySelector('iframe[src*="recaptcha"]')
              || typeof window.grecaptcha !== 'undefined'
              || ((document.body && document.body.innerText) ? document.body.innerText.toLowerCase().indexOf('recaptcha') !== -1 : false);
            if (hasRecaptchaExpected && !hasRecaptchaReady) {
              return 'WAIT_RECAPTCHA';
            }
            btn.click();
            emitBridge('phone_submitted', 'bbnow');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'submit_failed');
          }
        })();
    """.trimIndent()

    private fun bbNowProbeOtpScreenJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var toast = firstVisible('#email_mobile_no_toast_msg');
            if (toast && (toast.innerText || '').trim().length > 0) {
              return 'ERROR:' + toast.innerText.trim();
            }
            var otpInputs = allVisible('input[id^="otp-input-"]');
            var verifyBtn = firstVisible('#verify_and_continue_btn');
            if (otpInputs.length >= 6 || verifyBtn) {
              emitBridge('otp_screen', 'bbnow');
              return 'OTP_SCREEN';
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()

    private fun bbNowSubmitOtpJs(otpLiteral: String): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var otpInputs = allAccessibleInputs('input[id^="otp-input-"]');
            var digits = String($otpLiteral);
            if (otpInputs.length < digits.length) return 'NO_INPUT';
            var changed = false;
            for (var i = 0; i < digits.length; i++) {
              if (otpInputs[i].value !== digits.charAt(i)) {
                setNativeValue(otpInputs[i], digits.charAt(i));
                changed = true;
              }
            }
            var verifyBtn = firstVisible('#verify_and_continue_btn') || findVisibleButtonByText('VERIFY');
            if (!verifyBtn) return 'NO_BUTTON';
            if (changed || verifyBtn.disabled || verifyBtn.getAttribute('aria-disabled') === 'true') {
              return 'WAIT_ENABLE';
            }
            verifyBtn.click();
            emitBridge('otp_submitted', 'bbnow');
            return 'SUBMITTED';
          } catch (e) {
            return 'ERROR:' + (e && e.message ? e.message : 'otp_submit_failed');
          }
        })();
    """.trimIndent()

    private fun bbNowProbeVerifyJs(): String = """
        (function() {
          try {
            $SHARED_HELPERS
            var err = firstVisible('#error_label_on_login_signup');
            if (err && (err.innerText || '').trim().length > 0) {
              return 'INVALID_OTP';
            }
            var almostThere = firstVisible('#almost_there_scrn');
            if (almostThere) {
              emitBridge('verified', 'bbnow');
              return 'VERIFIED';
            }
            var popup = firstVisible('#login_signup_popup');
            var otpInputs = allVisible('input[id^="otp-input-"]');
            if (!popup && otpInputs.length === 0) {
              emitBridge('verified', 'bbnow');
              return 'VERIFIED';
            }
            return 'PENDING';
          } catch (e) {
            return 'PENDING';
          }
        })();
    """.trimIndent()
}
