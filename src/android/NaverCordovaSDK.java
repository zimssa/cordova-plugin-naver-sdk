package com.raccoondev85.plugin.naver;

import android.content.Context;
import android.util.Log;

import com.navercorp.nid.NaverIdLoginSDK;
import com.navercorp.nid.oauth.OAuthLoginCallback;
import com.navercorp.nid.oauth.NidOAuthBehavior;
import com.navercorp.nid.oauth.NidOAuthLogin;
import com.navercorp.nid.profile.NidProfileCallback;
import com.navercorp.nid.profile.data.NidProfileResponse;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import com.google.gson.Gson;

import java.util.Iterator;
// [임의 수정][Android] jhlee : 소셜 회원가입 간소화 - /nid/agreement REST 조회용 import > BEGIN
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
// [임의 수정][Android] jhlee : 소셜 회원가입 간소화 < END

public class NaverCordovaSDK extends CordovaPlugin {

    private static final String LOG_TAG = "NaverCordovaSDK";
    private static final boolean DEBUG_LOG = true;
    private NaverIdLoginSDK mOAuthLoginInstance;

    @Override
    protected void pluginInitialize() {
        super.pluginInitialize();

        try{
            NaverResources.initResources(cordova.getActivity().getApplication());

            mOAuthLoginInstance = NaverIdLoginSDK.INSTANCE;
            mOAuthLoginInstance.showDevelopersLog(DEBUG_LOG);
            mOAuthLoginInstance.initialize(cordova.getActivity(), NaverResources.OAUTH_CLIENT_ID,
                    NaverResources.OAUTH_CLIENT_SECRET, NaverResources.OAUTH_CLIENT_NAME);
        }catch (Exception e) {

        }
    }

    @Override
    public boolean execute(String action, JSONArray args, CallbackContext callbackContext) throws JSONException {
        if (action.equals("login")) {
            this.login(callbackContext);
            return true;
        } else if (action.equals("logout")) {
            this.logout(callbackContext);
            return true;
        } else if (action.equals("unlinkApp")) {
            this.unlinkApp(callbackContext);
            return true;
        } else if (action.equals("refreshAccessToken")) {
            this.refreshAccessToken(callbackContext);
            return true;
        } else if (action.equals("getAccessToken")) {
            this.getAccessToken(callbackContext);
            return true;
        }

        return false;
    }


    private void login(final CallbackContext callbackContext) {
        cordova.getActivity().runOnUiThread(new Runnable() {
            @Override
            public void run() {
                mOAuthLoginInstance.setBehavior(NidOAuthBehavior.DEFAULT);
                mOAuthLoginInstance.authenticate(cordova.getActivity(), new NaverOAuthLoginHandler(cordova.getActivity(), callbackContext));
            }
        });

    }


    private void logout(CallbackContext callbackContext) {
        mOAuthLoginInstance.logout();
        callbackContext.success();
    }


    private void unlinkApp(CallbackContext callbackContext) {
        Context context = cordova.getActivity();
        new NidOAuthLogin().callDeleteTokenApi(cordova.getActivity(), new OAuthLoginCallback() {
            @Override
            public void onSuccess() {
                callbackContext.success();
            }

            @Override
            public void onFailure(int i, String s) {
                errorCallback(callbackContext);
            }

            @Override
            public void onError(int i, String s) {
                errorCallback(callbackContext);
            }
        });

    }


    private void refreshAccessToken(CallbackContext callbackContext) {
        new NidOAuthLogin().callRefreshAccessTokenApi(cordova.getActivity(), new OAuthLoginCallback() {
            @Override
            public void onSuccess() {
                String accessToken = mOAuthLoginInstance.getAccessToken();
                callbackContext.success(accessToken);
            }

            @Override
            public void onFailure(int i, String s) {
                errorCallback(callbackContext);
            }

            @Override
            public void onError(int i, String s) {
                errorCallback(callbackContext);
            }
        });

    }


    private void getAccessToken(CallbackContext callbackContext) {
        String accessToken = mOAuthLoginInstance.getAccessToken();
        callbackContext.success(accessToken);
    }

    private void errorCallback(CallbackContext callbackContext) {
        JSONObject resultObject = new JSONObject();
        try {

            String errorCode = mOAuthLoginInstance.getLastErrorCode().getCode();
            String errorDescription = mOAuthLoginInstance.getLastErrorDescription();

            resultObject.put("code", errorCode);
            resultObject.put("description", errorDescription);

            callbackContext.error(resultObject);

        } catch (Exception e) {
            callbackContext.error(e.getMessage());
        }
    }

    private class NaverOAuthLoginHandler implements OAuthLoginCallback {

        private CallbackContext mCallbackContext;
        private Context mContext;


        NaverOAuthLoginHandler(Context context, CallbackContext callbackContext) {
            mContext = context;
            mCallbackContext = callbackContext;
        }

        @Override
        public void onError(int i, String s) {
            errorCallback(mCallbackContext);
        }

        @Override
        public void onFailure(int i, String s) {
            errorCallback(mCallbackContext);
        }

        @Override
        public void onSuccess() {
            try {
                new NidOAuthLogin().callProfileApi(new NidProfileCallback<NidProfileResponse>() {
                    @Override
                    public void onSuccess(NidProfileResponse nidProfileResponse) {
                        Gson gson = new Gson();

                        JSONObject resultObject = new JSONObject();

                        try{
                            String jsonString = gson.toJson(nidProfileResponse);
                            JSONObject prop = new JSONObject(jsonString);

                            String accessToken = mOAuthLoginInstance.getAccessToken();
                            String refreshToken = mOAuthLoginInstance.getRefreshToken();
                            long expiresAt = mOAuthLoginInstance.getExpiresAt();
                            String tokenType = mOAuthLoginInstance.getTokenType();

                            JSONObject userinfo = new JSONObject();

                            userinfo.put("accessToken", accessToken);
                            userinfo.put("refreshToken", refreshToken);
                            userinfo.put("expiresAt", expiresAt);
                            userinfo.put("tokenType", tokenType);

                            JSONObject profileResponse = (JSONObject) prop.get("response");
                            JSONObject[] objs = new JSONObject[] { userinfo, profileResponse };

                            for (JSONObject obj : objs) {
                                Iterator it = obj.keys();
                                while (it.hasNext()) {
                                    String key = (String)it.next();
                                    resultObject.put(key, obj.get(key));
                                }
                            }

                            // [임의 수정][Android] jhlee : 소셜 회원가입 간소화 - phone/marketingAgreements 추가 > BEGIN
                            // JS 계약 키(phone)에 프로필 mobile 값을 매핑(없으면 빈 문자열)
                            resultObject.put("phone", profileResponse.optString("mobile", ""));
                            // /nid/agreement(약관 동의 termCode)를 백그라운드에서 조회한 뒤 결과에 더해 콜백을 보낸다.
                            // 조회 실패 시 빈 배열로 진행(로그인 자체는 성공 처리 → JS 폴백).
                            fetchAgreementTagsAndComplete(accessToken, resultObject, mCallbackContext);
                            // [임의 수정][Android] jhlee : 소셜 회원가입 간소화 < END
                        }catch (Exception e){
                            e.printStackTrace();
                            mCallbackContext.error(e.getMessage());
                        }
                    }

                    @Override
                    public void onFailure(int i, String s) {
                        errorCallback(mCallbackContext);
                    }

                    @Override
                    public void onError(int i, String s) {
                        errorCallback(mCallbackContext);
                    }
                });
            } catch (Exception e) {
                mCallbackContext.error(e.getMessage());
            }
        }
    }

    // [임의 수정][Android] jhlee : 소셜 회원가입 간소화 - /nid/agreement 동의 termCode 조회 후 콜백 완료 > BEGIN
    // 네트워크 호출이므로 Cordova 스레드풀에서 실행한다. 실패하면 marketingAgreements를 빈 배열로 두고 그대로 성공 콜백을 보낸다.
    private void fetchAgreementTagsAndComplete(final String accessToken,
                                               final JSONObject resultObject,
                                               final CallbackContext callbackContext) {
        cordova.getThreadPool().execute(new Runnable() {
            @Override
            public void run() {
                JSONArray agreedTags = new JSONArray();
                HttpURLConnection conn = null;

                try {
                    URL url = new URL("https://openapi.naver.com/v1/nid/agreement");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setRequestProperty("Authorization", "Bearer " + accessToken);
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);

                    if (conn.getResponseCode() == 200) {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        reader.close();

                        JSONObject json = new JSONObject(sb.toString());
                        JSONArray agreementInfos = json.optJSONArray("agreementInfos");
                        if (agreementInfos != null) {
                            for (int i = 0; i < agreementInfos.length(); i++) {
                                JSONObject info = agreementInfos.optJSONObject(i);
                                if (info != null) {
                                    String termCode = info.optString("termCode", "");
                                    if (!termCode.isEmpty()) {
                                        agreedTags.put(termCode);
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    Log.e(LOG_TAG, "fetch agreement fail", e);
                } finally {
                    if (conn != null) {
                        conn.disconnect();
                    }
                }

                try {
                    resultObject.put("marketingAgreements", agreedTags);
                } catch (JSONException e) {
                    Log.e(LOG_TAG, "put marketingAgreements fail", e);
                }

                callbackContext.success(resultObject);
            }
        });
    }
    // [임의 수정][Android] jhlee : 소셜 회원가입 간소화 < END
}
