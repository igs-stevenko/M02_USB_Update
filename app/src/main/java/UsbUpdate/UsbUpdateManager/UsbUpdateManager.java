package UsbUpdate.UsbUpdateManager;

import android.content.Context;
import android.util.Log;

import EnvVar.EnvVar;
import UpdateControl.UpdateMethod;
import UsbUpdate.UsbUpdateStatusCtrl.UsbUpdateStatusCtrl;
import UsbUpdate.UsbVarDefine.UsbVar;
import UsbUpdate.UsbVarDefine.UsbVarDefine;
import model.FileControl.FileControl;

public class UsbUpdateManager {

    private Context sContext;
    private UpdateMethod mUsbUpdateMethod;

    public UsbUpdateManager(Context mContext){
        sContext = mContext;
        mUsbUpdateMethod = new UpdateMethod(sContext);
    }
    public void USB_Update_Init() {

        UsbVar.UpdateStatus = UsbVarDefine.START;
        FileControl.RemoveFolder(EnvVar.TMP_PATH);
        /* 清除OTA的狀態，只要有進入FOTA，都將OTA的檔案刪除 */
        FileControl.RemoveFile(EnvVar.OTA_STATUS_FILE);
        FileControl.RemoveFolder(EnvVar.DOWNLOAD_PATH);

    }

    public void USB_Update_Finish() {

        UsbVar.UpdateStatus = UsbVarDefine.UPDATEFINISH;
        //todo 加入try catch
        FileControl.CopyFile(EnvVar.TMP_PATH + EnvVar.INFO_GAME_FILE, EnvVar.MEDIA_PATH + EnvVar.INFO_GAME_FILE);
        FileControl.CopyFile(EnvVar.TMP_PATH + EnvVar.INFO_SYSTEM_FILE, EnvVar.MEDIA_PATH + EnvVar.INFO_SYSTEM_FILE);
        FileControl.RemoveFolder(EnvVar.TMP_PATH);
        /*【防呆檢查】: 更新完畢，刪除旗標檔案，使下次可以進入一般流程*/
        UsbUpdateStatusCtrl.UsbUpdate_FileRemove();
    }

    public void USB_Update_Failed(int ErrorCode) {

        UsbVar.UpdateStatus = ErrorCode;

    }

    public void USB_Update_SAMEVERSION() {

        UsbVar.UpdateStatus = UsbVarDefine.SAMEVERSION;
        /*【防呆檢查】: 相同版本不更新，仍然嘗試刪除旗標檔案，使下次可以進入一般流程*/
        UsbUpdateStatusCtrl.UsbUpdate_FileRemove();
    }

    int IsSameProject(){
        int rtn = 0;

        String ProjectName = FileControl.ReadStringFromFile(EnvVar.USB_INFO_PROJNAME_FILE_PATH);
        Log.d(TAGS, "Target ProjectName = " + ProjectName);
        if(ProjectName.equals(EnvVar.PROJECT_NAME)){
            Log.d(TAGS, "Same ProjectName");
            return 0;
        }
        else{
            Log.d(TAGS, "Defernet ProjectName");
            return -1;
        }
    }


    public int USB_Update(){
        try {
            int rtn = 0;
            boolean IsGameSameVer = false;
            boolean IsSystemSameVer = false;

            Log.d(TAGS, "UpdateThread Start");



            if(UsbUpdateStatusCtrl.UsbUpdate_FileExist() != true){
                /* 先檢查是否Game與System版本相同，若都相同則不更新 */
                IsGameSameVer = mUsbUpdateMethod.IsSameVersion(EnvVar.USB_INFO_GAME_FILE_PATH,EnvVar.MEDIA_PATH + EnvVar.INFO_GAME_FILE);
                IsSystemSameVer = mUsbUpdateMethod.IsSameVersion(EnvVar.USB_INFO_SYSTEM_FILE_PATH,EnvVar.MEDIA_PATH + EnvVar.INFO_SYSTEM_FILE);

                if(IsGameSameVer == true && IsSystemSameVer == true){
                    return UsbVarDefine.SAMEVERSION;
                }
            }

            /*【防呆檢查】: 更新時建立更新檔案旗標，代表狀態為"更新中"*/
            if(UsbUpdateStatusCtrl.UsbUpdate_FileCreate() != true){
                /*創建FOTA_Update.bin失敗，不要進行更新*/
                return UsbVarDefine.UPDATE_STATUS_FILECREATE_FAILED;
            }

            /* 判斷更新包與當前系統是否為相同專案 */
            rtn = IsSameProject();
            if(rtn < 0) {
                return UsbVarDefine.DEFERENT_PROJECT_NAME;
            }

            /* 取得Game更新包的Size */
            UsbVar.UpdateFileSize = FileControl.GetFileSize( EnvVar.USB_ENC_GAME_FILE_PATH);

            /* 複製遊戲&系統更新包到tmp下 */
            UsbVar.UpdateStatus = UsbVarDefine.COPYFILE;

            Log.d(TAGS, "CopyUpdateFile Start");
            rtn = CopyUpdateFile();
            if(rtn < 0) {
                return UsbVarDefine.COPYFILE_FAILED;
            }

            /* 檢查遊戲&系統更新包的完整性 */
            UsbVar.UpdateStatus = UsbVarDefine.CHECKFILE;

            Log.d(TAGS, "CheckFile Start");
            rtn = mUsbUpdateMethod.CheckFile(EnvVar.TMP_PATH + EnvVar.ENC_GAME_FILE, EnvVar.TMP_PATH + EnvVar.INFO_GAME_FILE);
            if(rtn < 0) {
                return UsbVarDefine.CHECKFILE_FAILED;
            }

            rtn = mUsbUpdateMethod.CheckFile(EnvVar.TMP_PATH + EnvVar.ENC_SYSTEM_FILE, EnvVar.TMP_PATH + EnvVar.INFO_SYSTEM_FILE);
            if(rtn < 0) {
                return UsbVarDefine.CHECKFILE_FAILED;
            }

            /* 刪除該刪的檔案*/
            Log.d(TAGS, "Remove Start");
            FileControl.RemoveFolder(EnvVar.MEDIA_PATH);
            FileControl.RemoveFile(EnvVar.TMP_APK_PATH);
            FileControl.RemoveFile(EnvVar.TMP_README_PATH);

            /* 解密遊戲更新包 */
            UsbVar.UpdateStatus = UsbVarDefine.DECRYPTFILE;
            Log.d(TAGS, "DecryptFile Start");
            rtn = mUsbUpdateMethod.DecryptFile(EnvVar.TMP_PATH + EnvVar.ENC_GAME_FILE, EnvVar.TMP_PATH + EnvVar.DEC_GAME_FILE);
            if(rtn < 0) {
                return UsbVarDefine.DECRYPTFILE_FAILED;
            }

            /* 計算遊戲明文zip檔案的md5 */
            String calcMd5 = mUsbUpdateMethod.calcFileMd5(EnvVar.TMP_PATH + EnvVar.DEC_GAME_FILE);
            if (calcMd5 == null) {
                Log.e(TAGS, "Failed to calculate MD5 of decrypted file");
                return UsbVarDefine.DECRYPTFILE_FAILED;
            }
            /* 讀取PF檔：若PF.txt不存在，為兼容舊版本則跳過此MD5檢查 */
            String pfFilePath = EnvVar.TMP_PATH + EnvVar.PF_FILE;
            if (!new java.io.File(pfFilePath).exists()) {
                Log.w(TAGS, "PF.txt not found, skip plaintext MD5 verification for backward compatibility");
            } else {
                String expectedMd5 = mUsbUpdateMethod.readExpectedMd5(pfFilePath);
                if (expectedMd5 == null) {
                    Log.e(TAGS, "Failed to read expected MD5 from PF.txt");
                    return UsbVarDefine.DECRYPTFILE_FAILED;
                }
                /* 比對兩個內容是否相同 */
                Log.d(TAGS, "Calculated MD5: " + calcMd5);
                Log.d(TAGS, "Expected MD5:   " + expectedMd5);

                if (!calcMd5.equalsIgnoreCase(expectedMd5)) {
                    Log.e(TAGS, "MD5 mismatch! Decryption verification failed.");
                    return UsbVarDefine.DECRYPTFILE_FAILED;
                }
            }

            /* 解密系統更新包 */
            rtn = mUsbUpdateMethod.DecryptFile(EnvVar.TMP_PATH + EnvVar.ENC_SYSTEM_FILE, EnvVar.TMP_PATH + EnvVar.DEC_SYSTEM_FILE);
            if(rtn < 0) {
                return UsbVarDefine.DECRYPTFILE_FAILED;
            }

            /* 解壓縮遊戲&系統更新包 */
            UsbVar.UpdateStatus = UsbVarDefine.UNZIPFILE;

            Log.d(TAGS, "UnzipFileWithoutFristName Start");
            rtn = mUsbUpdateMethod.UnzipFileWithoutFristName(EnvVar.TMP_PATH + EnvVar.DEC_GAME_FILE, EnvVar.DATA_PATH);
            if(rtn < 0) {
                return UsbVarDefine.UNZIPFILE_FAILED;
            }

            rtn = mUsbUpdateMethod.UnzipFile(EnvVar.TMP_PATH + EnvVar.DEC_SYSTEM_FILE, EnvVar.TMP_PATH);
            if(rtn < 0) {
                return UsbVarDefine.UNZIPFILE_FAILED;
            }

            /* OTA歷史紀錄檔 (選配)：放在遊戲包解壓之後，確保以ota_history_enc.zip的內容為準；失敗不中斷更新 */
            UpdateOtaHistory();

            /* 更新遊戲App */
            UsbVar.UpdateStatus = UsbVarDefine.UPDATEAPP;

            Log.d(TAGS, "UpdateApp Start");
            rtn = mUsbUpdateMethod.UpdateApp(EnvVar.TMP_APK_PATH);
            if(rtn < 0) {
                return UsbVarDefine.UPDATEAPP_FAILED;
            }

           /*
            UsbVar.UpdateStatus = UsbVarDefine.UPDATEMEDIA;

            rtn = mUsbUpdateMethod.UpdateMedia(EnvVar.TMP_MEDIA_PATH, EnvVar.MEDIA_PATH);
            if(rtn < 0) {
                return UsbVarDefine.UPDATEMEDIA_FAILED;
            }
            */

            /* 更新系統 */
            UsbVar.UpdateStatus = UsbVarDefine.UPDATESYSTEM;

            mUsbUpdateMethod.SendBroadCastUpdateSystem();
            mUsbUpdateMethod.WaitForCompleted();
            if( mUsbUpdateMethod.IsSystemUpdateSuccess() == false) {
                return UsbVarDefine.UPDATESYSTEM_FAILED;
            }

            return 0;

        } catch(Exception e){
            return UsbVarDefine.UNKNOW_FAILED;
        }
    }

    private int CopyUpdateFile(){

        int rtn = 0;

        String sourceFile = EnvVar.USB_ENC_GAME_FILE_PATH;
        String targetFile = EnvVar.TMP_PATH + EnvVar.ENC_GAME_FILE;

        rtn = FileControl.CopyFile(sourceFile, targetFile);
        if(rtn < 0){
            return rtn;
        }

        sourceFile = EnvVar.USB_INFO_GAME_FILE_PATH;
        targetFile = EnvVar.TMP_PATH + EnvVar.INFO_GAME_FILE;

        rtn = FileControl.CopyFile(sourceFile, targetFile);
        if(rtn < 0){
            return rtn;
        }

        sourceFile = EnvVar.USB_ENC_SYSTEM_FILE_PATH;
        targetFile = EnvVar.TMP_PATH + EnvVar.ENC_SYSTEM_FILE;

        rtn = FileControl.CopyFile(sourceFile, targetFile);
        if(rtn < 0){
            return rtn;
        }

        sourceFile = EnvVar.USB_INFO_SYSTEM_FILE_PATH;
        targetFile = EnvVar.TMP_PATH + EnvVar.INFO_SYSTEM_FILE;

        rtn = FileControl.CopyFile(sourceFile, targetFile);

        sourceFile = EnvVar.USB_INFO_PF_FILE_PATH;
        targetFile = EnvVar.TMP_PATH + EnvVar.PF_FILE;

        rtn = FileControl.CopyFile(sourceFile, targetFile);
        if(rtn < 0){
            return rtn;
        }

        return rtn;
    }

    /*
     * 若USB碟內有 ota_history_enc.zip：
     *   1. 複製到 /data/tmp/ota_history/
     *   2. 用與更新包相同的AES方式解密成 ota_history.zip
     *   3. 解壓 (打包指令為 zip -j，檔案在zip根目錄)
     *   4. 將 OTA_Service.xml 與 otaprop.properties 複製到 /data/download/
     * 檔案不存在時不做任何事。回傳 0 = 成功或略過，< 0 = 失敗。
     */
    private int UpdateOtaHistory() {
        String usbEncPath = EnvVar.USB_OTA_HISTORY_ENC_FILE_PATH;
        if (usbEncPath == null || usbEncPath.equals("") || !new java.io.File(usbEncPath).isFile()) {
            Log.d(TAGS, "ota_history_enc.zip not found, skip");
            return 0;
        }

        Log.d(TAGS, "UpdateOtaHistory Start : " + usbEncPath);
        try {
            String tmpDir = EnvVar.OTA_HISTORY_TMP_PATH;
            String encFile = tmpDir + EnvVar.OTA_HISTORY_ENC_FILE;
            String decFile = tmpDir + EnvVar.OTA_HISTORY_DEC_FILE;

            FileControl.RemoveFolder(tmpDir);
            new java.io.File(tmpDir).mkdirs();

            if (FileControl.CopyFile(usbEncPath, encFile) < 0) {
                Log.e(TAGS, "UpdateOtaHistory : copy enc file failed");
                return -1;
            }

            if (mUsbUpdateMethod.DecryptFile(encFile, decFile) < 0) {
                Log.e(TAGS, "UpdateOtaHistory : decrypt failed");
                return -2;
            }

            if (mUsbUpdateMethod.UnzipFile(decFile, tmpDir) < 0) {
                Log.e(TAGS, "UpdateOtaHistory : unzip failed");
                return -3;
            }

            /* 先確認兩個檔案都有解出來，才開始複製，避免只更新到其中一個 */
            for (String name : EnvVar.OTA_HISTORY_FILES) {
                if (!new java.io.File(tmpDir + name).isFile()) {
                    Log.e(TAGS, "UpdateOtaHistory : " + name + " not found in " + EnvVar.OTA_HISTORY_DEC_FILE);
                    return -4;
                }
            }

            java.io.File targetDir = new java.io.File(EnvVar.OTA_HISTORY_TARGET_PATH);
            if (!targetDir.isDirectory() && !targetDir.mkdirs()) {
                Log.e(TAGS, "UpdateOtaHistory : create " + EnvVar.OTA_HISTORY_TARGET_PATH + " failed");
                return -5;
            }

            for (String name : EnvVar.OTA_HISTORY_FILES) {
                if (FileControl.CopyFile(tmpDir + name, EnvVar.OTA_HISTORY_TARGET_PATH + name) < 0) {
                    Log.e(TAGS, "UpdateOtaHistory : copy " + name + " failed");
                    return -6;
                }
                Log.d(TAGS, "UpdateOtaHistory : " + name + " -> " + EnvVar.OTA_HISTORY_TARGET_PATH);
            }

            Log.d(TAGS, "UpdateOtaHistory Finish");
            return 0;
        } catch (Exception e) {
            Log.e(TAGS, "UpdateOtaHistory Exception", e);
            return -7;
        } finally {
            FileControl.RemoveFolder(EnvVar.OTA_HISTORY_TMP_PATH);
        }
    }

    static String TAGS = "## [KO] UsbUpdateManager";
}
