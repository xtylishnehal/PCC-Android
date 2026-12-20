package in.progressivecoachingcentre.app;

import android.annotation.SuppressLint;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.appcompat.app.AppCompatActivity;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialCancellationException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String START_URL = "https://app.progressivecoachingcentre.in/";
    private WebView webView;
    private FirebaseAuth firebaseAuth;
    private CredentialManager credentialManager;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        firebaseAuth = FirebaseAuth.getInstance();
        credentialManager = CredentialManager.create(this);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setSupportMultipleWindows(false);

        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        cookieManager.setAcceptThirdPartyCookies(webView, true);

        webView.addJavascriptInterface(new NativeAuthBridge(), "PCCNativeAuth");


        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.contains("accounts.google.com") || url.contains("firebaseapp.com/__/auth")) {
                    startNativeGoogleSignIn();
                    return true;
                }
                return false;
            }
        });

        webView.loadUrl(START_URL);
    }

    private void startNativeGoogleSignIn() {
        String webClientId = getString(R.string.default_web_client_id);

        GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(false)
                .build();

        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build();

        credentialManager.getCredentialAsync(
                this,
                request,
                null,
                Executors.newSingleThreadExecutor(),
                new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        try {
                            GoogleIdTokenCredential credential =
                                    GoogleIdTokenCredential.createFrom(response.getCredential().getData());
                            String idToken = credential.getIdToken();
                            if (idToken == null || idToken.isEmpty()) {
                                notifyWebError("TOKEN_PARSE_ERROR");
                                return;
                            }
                            authenticateFirebaseAndBridge(idToken);
                        } catch (Exception e) {
                            notifyWebError("TOKEN_PARSE_ERROR");
                        }
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        if (e instanceof GetCredentialCancellationException) {
                            notifyWebError("CANCELLED");
                        } else {
                            notifyWebError("CREDENTIAL_ERROR");
                        }
                    }
                }
        );
    }

    private void authenticateFirebaseAndBridge(String idToken) {
        AuthCredential credential = GoogleAuthProvider.getCredential(idToken, null);
        firebaseAuth.signInWithCredential(credential)
                .addOnCompleteListener(this, task -> {
                    if (task.isSuccessful()) {
                        sendIdTokenToWeb(idToken);
                    } else {
                        notifyWebError("FIREBASE_AUTH_FAILED");
                    }
                });
    }

    private void sendIdTokenToWeb(String idToken) {
        String escaped = idToken.replace("\\", "\\\\").replace("'", "\\'");
        String js = "window.PCC_ON_NATIVE_GOOGLE_TOKEN && window.PCC_ON_NATIVE_GOOGLE_TOKEN('" + escaped + "');";
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    private void notifyWebError(String code) {
        String js = "window.PCC_ON_NATIVE_GOOGLE_ERROR && window.PCC_ON_NATIVE_GOOGLE_ERROR('" + code + "');";
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    private class NativeAuthBridge {
        @JavascriptInterface
        public void signInWithGoogle() {
            runOnUiThread(() -> startNativeGoogleSignIn());
        }

        @JavascriptInterface
        public void signOutGoogle() {
            firebaseAuth.signOut();
            runOnUiThread(() ->
                    webView.evaluateJavascript("window.PCC_ON_NATIVE_SIGNOUT && window.PCC_ON_NATIVE_SIGNOUT();", null)
            );
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
