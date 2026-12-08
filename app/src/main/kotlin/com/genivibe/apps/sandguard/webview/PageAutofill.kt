package com.genivibe.apps.sandguard.webview

import org.json.JSONObject

/** What a fill attempt actually managed to put on the page. */
data class FillResult(
    val username: Boolean = false,
    val password: Boolean = false,
    val otp: Boolean = false,
    /** Whether the page's own sign-in button was pressed afterwards. */
    val submitted: Boolean = false,
    val passwordFields: Int = 0,
    val otpFields: Int = 0,
) {
    val filledAnything: Boolean get() = username || password || otp
}

/**
 * Fills a login form from inside the page.
 *
 * A WebView gets no help from the site: the script has to recognise the fields
 * the way a person does - a visible password box, the text box above it, a code
 * box that may be one field or six. Values are written through the native
 * setter and followed by input/change events, because frameworks ignore a value
 * that appears without them.
 */
object PageAutofill {

    fun script(
        username: String?,
        password: String?,
        otp: String?,
        submit: Boolean = false,
    ): String = """
        (function(username, password, otp, submit) {
          function visible(element) {
            if (!element || element.disabled || element.readOnly) return false;
            var style = window.getComputedStyle(element);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') return false;
            var rect = element.getBoundingClientRect();
            return rect.width > 0 && rect.height > 0;
          }

          function hint(element) {
            return [
              element.getAttribute('autocomplete'), element.getAttribute('name'), element.id,
              element.getAttribute('placeholder'), element.getAttribute('aria-label'),
              element.getAttribute('inputmode'), element.type
            ].join(' ').toLowerCase();
          }

          function setValue(element, value) {
            var prototype = Object.getPrototypeOf(element);
            var descriptor = Object.getOwnPropertyDescriptor(prototype, 'value')
              || Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
            try { element.focus(); } catch (ignored) {}
            if (descriptor && descriptor.set) { descriptor.set.call(element, value); } else { element.value = value; }
            element.dispatchEvent(new Event('input', { bubbles: true }));
            element.dispatchEvent(new Event('change', { bubbles: true }));
            try { element.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true })); } catch (ignored) {}
          }

          // The code field, in order of how sure we are:
          //   1. what the field calls itself outright (id/name "otp", or the
          //      autocomplete hint browsers agree on)
          //   2. anything whose labels read like a verification code
          //   3. a row of one-character boxes
          function otpCandidates(inputs, otpPattern) {
            var named = inputs.filter(function (element) {
              var id = (element.id || '').toLowerCase();
              var name = (element.getAttribute('name') || '').toLowerCase();
              var complete = (element.getAttribute('autocomplete') || '').toLowerCase();
              return element.type !== 'password' &&
                (id === 'otp' || name === 'otp' || complete === 'one-time-code');
            });
            if (named.length > 0) return named;

            var hinted = inputs.filter(function (element) {
              return element.type !== 'password' && otpPattern.test(hint(element));
            });
            if (hinted.length > 0) return hinted;

            return inputs.filter(function (element) {
              return element.type !== 'password' && element.maxLength === 1;
            });
          }

          // Pressing the page's own button, rather than submitting the form
          // behind its back: a single-page login usually hangs its work off the
          // click, and a bare form.submit() would skip all of it. The form is
          // the fallback for the pages that are still plain HTML.
          function submitAround(field) {
            if (!field) return false;
            var form = field.form;
            var scope = form || document;
            var buttons = [].slice.call(scope.querySelectorAll(
              'button[type=submit], input[type=submit], button:not([type]), button[type=button], [role=button]'
            )).filter(visible);
            var wording = /log ?in|sign ?in|submit|continue|next|verify|confirm|로그인|확인|계속|다음|인증/i;
            var button = buttons.filter(function (element) {
              var type = (element.getAttribute('type') || '').toLowerCase();
              if (type === 'submit') return true;
              var text = (element.innerText || element.value || element.getAttribute('aria-label') || '');
              return wording.test(text);
            })[0];
            if (button) { button.click(); return true; }
            if (form) {
              if (form.requestSubmit) { form.requestSubmit(); } else { form.submit(); }
              return true;
            }
            return false;
          }

          var inputs = [].slice.call(document.querySelectorAll('input, textarea')).filter(visible);
          var passwords = inputs.filter(function (element) { return element.type === 'password'; });

          var userPattern = /user|email|login|account|\bid\b|userid|아이디|이메일|계정/;
          var otpPattern = /one-?time|otp|totp|2fa|mfa|auth.?code|verif|security.?code|인증|보안.?코드|일회용/;

          var result = { username: false, password: false, otp: false, submitted: false,
                         passwordFields: passwords.length, otpFields: 0 };

          // The password box anchors everything: the ID field is the text input
          // that precedes it, unless something is explicitly marked as one.
          var passwordField = passwords[0] || null;
          var userField = null;
          var explicitUser = inputs.filter(function (element) {
            return (element.getAttribute('autocomplete') || '').indexOf('username') >= 0;
          })[0];
          if (explicitUser) {
            userField = explicitUser;
          } else if (passwordField) {
            var beforePassword = inputs.slice(0, inputs.indexOf(passwordField)).filter(function (element) {
              return element.type === 'text' || element.type === 'email' || element.type === 'tel';
            });
            userField = beforePassword[beforePassword.length - 1] || null;
          }
          if (!userField) {
            userField = inputs.filter(function (element) {
              return (element.type === 'text' || element.type === 'email') && userPattern.test(hint(element));
            })[0] || null;
          }

          if (username && userField) { setValue(userField, username); result.username = true; }
          if (password && passwordField) { setValue(passwordField, password); result.password = true; }

          if (otp) {
            var otpFields = otpCandidates(inputs, otpPattern);
            result.otpFields = otpFields.length;
            if (otpFields.length === 1) {
              setValue(otpFields[0], otp);
              result.otp = true;
            } else if (otpFields.length >= otp.length) {
              for (var index = 0; index < otp.length; index++) {
                setValue(otpFields[index], otp.charAt(index));
              }
              result.otp = true;
            }
          }

          // A frameworks-first pause: the page has just been handed input and
          // change events, and a form that validates on them needs a turn of
          // the loop before its submit button means anything.
          if (submit && (result.password || result.otp || result.username)) {
            var anchor = result.otp ? otpCandidates(inputs, otpPattern)[0]
              : (passwordField || userField);
            result.submitted = true;
            setTimeout(function () { submitAround(anchor); }, 150);
          }

          return result;
        })(${quote(username)}, ${quote(password)}, ${quote(otp)}, $submit);
    """.trimIndent()

    /**
     * Reports whether a code field is on the page and still empty.
     *
     * Two-step logins put the code on the screen *after* the password is
     * accepted, so filling once is not enough: the session watches for the
     * field to appear and fills a freshly generated code then.
     */
    fun otpProbeScript(): String = """
        (function () {
          function visible(element) {
            if (!element || element.disabled || element.readOnly) return false;
            var style = window.getComputedStyle(element);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') return false;
            var rect = element.getBoundingClientRect();
            return rect.width > 0 && rect.height > 0;
          }
          function hint(element) {
            return [
              element.getAttribute('autocomplete'), element.getAttribute('name'), element.id,
              element.getAttribute('placeholder'), element.getAttribute('aria-label'),
              element.getAttribute('inputmode'), element.type
            ].join(' ').toLowerCase();
          }
          var otpPattern = /one-?time|otp|totp|2fa|mfa|auth.?code|verif|security.?code|인증|보안.?코드|일회용/;
          var inputs = [].slice.call(document.querySelectorAll('input, textarea')).filter(visible);
          var fields = inputs.filter(function (element) {
            var id = (element.id || '').toLowerCase();
            var name = (element.getAttribute('name') || '').toLowerCase();
            var complete = (element.getAttribute('autocomplete') || '').toLowerCase();
            return element.type !== 'password' &&
              (id === 'otp' || name === 'otp' || complete === 'one-time-code' || otpPattern.test(hint(element)));
          });
          var empty = fields.filter(function (element) { return !element.value; });
          return { present: fields.length > 0, empty: empty.length > 0 };
        })();
    """.trimIndent()

    /**
     * Whether the page is showing somewhere to sign in.
     *
     * An empty visible password box, or an empty code box on the second step of
     * a two-step login. A filled form is not offered again, so a page the user
     * has already signed into stays quiet.
     */
    fun loginProbeScript(): String = """
        (function () {
          function visible(element) {
            if (!element || element.disabled || element.readOnly) return false;
            var style = window.getComputedStyle(element);
            if (style.visibility === 'hidden' || style.display === 'none' || style.opacity === '0') return false;
            var rect = element.getBoundingClientRect();
            return rect.width > 0 && rect.height > 0;
          }
          var inputs = [].slice.call(document.querySelectorAll('input')).filter(visible);
          var password = inputs.filter(function (element) {
            return element.type === 'password' && !element.value;
          });
          var code = inputs.filter(function (element) {
            var id = (element.id || '').toLowerCase();
            var name = (element.getAttribute('name') || '').toLowerCase();
            var complete = (element.getAttribute('autocomplete') || '').toLowerCase();
            return element.type !== 'password' && !element.value &&
              (id === 'otp' || name === 'otp' || complete === 'one-time-code');
          });
          return { login: password.length > 0 || code.length > 0 };
        })();
    """.trimIndent()

    fun parseLoginProbe(json: String?): Boolean {
        val payload = json?.takeIf { it.isNotBlank() && it != "null" } ?: return false
        return runCatching { JSONObject(payload).optBoolean("login") }.getOrDefault(false)
    }

    fun parseOtpProbe(json: String?): Boolean {
        val payload = json?.takeIf { it.isNotBlank() && it != "null" } ?: return false
        return runCatching {
            val parsed = JSONObject(payload)
            parsed.optBoolean("present") && parsed.optBoolean("empty")
        }.getOrDefault(false)
    }

    fun parse(json: String?): FillResult {
        val payload = json?.takeIf { it.isNotBlank() && it != "null" } ?: return FillResult()
        return runCatching {
            val parsed = JSONObject(payload)
            FillResult(
                username = parsed.optBoolean("username"),
                password = parsed.optBoolean("password"),
                otp = parsed.optBoolean("otp"),
                submitted = parsed.optBoolean("submitted"),
                passwordFields = parsed.optInt("passwordFields"),
                otpFields = parsed.optInt("otpFields"),
            )
        }.getOrDefault(FillResult())
    }

    /** JSON-quotes a value for embedding in the script, or `null` when absent. */
    private fun quote(value: String?): String =
        if (value == null) "null" else JSONObject.quote(value)
}
