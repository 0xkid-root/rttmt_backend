package com.rttmt.modules.document.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * ImageKit configuration, bound from {@code rttmt.imagekit.*}. 
 *
 * <p><b>Secrets never hardcoded/logged/returned.</b> `privateKey`. 
 * publicKey. urlEndpoint. 
 */
@ConfigurationProperties(prefix = "rttmt.imagekit")
public class ImageKitProperties {

    /** ImageKit public key. Env {@code IMAGEKIT_PUBLIC_KEY}. Not private. */
    private String publicKey = "";

    /** ImageKit private key. Secret. Env {@code IMAGEKIT_PRIVATE_KEY}. Never logged/returned. */
    private String privateKey = "";

    /** ImageKit URL endpoint (e.g. https://ik.imagekit.io/...). Env {@code IMAGEKIT_URL_ENDPOINT}. */
    private String urlEndpoint = "";

    /** Backend-controlled base folder. NOT client-supplied. */
    private String folder = "/rttmt/onboarding-documents";

    /** Signed delivery URL expiry seconds. */
    private int signedUrlExpirySeconds = 300;

    public String getPublicKey() { return publicKey; }
    public void setPublicKey(String publicKey) { this.publicKey = publicKey; }
    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String privateKey) { this.privateKey = privateKey; }
    public String getUrlEndpoint() { return urlEndpoint; }
    public void setUrlEndpoint(String urlEndpoint) { this.urlEndpoint = urlEndpoint; }
    public String getFolder() { return folder; }
    public void setFolder(String folder) { this.folder = folder; }
    public int getSignedUrlExpirySeconds() { return signedUrlExpirySeconds; }
    public void setSignedUrlExpirySeconds(int signedUrlExpirySeconds) { this.signedUrlExpirySeconds = signedUrlExpirySeconds; }

    /** Never include secrets. */
    @Override public String toString() { return "ImageKitProperties{publicKey=***, privateKey=***, urlEndpoint=" + urlEndpoint + ", folder=" + folder + "}"; }
}
