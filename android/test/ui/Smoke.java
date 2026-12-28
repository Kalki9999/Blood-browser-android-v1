package dev.blood.browser;
import android.view.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={28,35},manifest=Config.NONE)
public class Smoke {
  View find(View view,String label) {
    if(view instanceof TextView && ((TextView)view).getText().toString().equals(label)) return view;
    if(view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup)view;
      for (int i=0;i<group.getChildCount();i++) {
        View v=find(group.getChildAt(i),label); if(v!=null)return v;
      }
    }
    return null;
  }
  @Test public void openArchive() throws Exception {
    try(var controller=Robolectric.buildActivity(Browser.class).setup()) {
      Browser activity=controller.get();
      View root=activity.getWindow().getDecorView();
      assertNotNull(find(root,"Blood Browser"));
      String page="{\"title\":\"Sample\",\"text\":\"Saved story\",\"links\":[{\"url\":\"https://test.org/go\",\"text\":\"Next\",\"internal\":true}]}";
      try(Archive db=new Archive(activity)){
        db.save("https://test.org","Sample",page);
        assertEquals(page,db.load("https://test.org"));
        find(root,"Saved").performClick();
        ((View)find(root,"Sample").getParent()).performClick();
        assertNotNull(find(root,"Saved story"));
        find(root,"Links 1").performClick();
        assertNotNull(find(root,"Next"));
        activity.onBackPressed();
        assertNotNull(find(root,"Saved story"));
        activity.onBackPressed();
        assertNotNull(find(root,"Saved pages"));
        find(root,"Home").performClick();
        assertNotNull(find(root,"Blood Browser"));
        db.delete("https://test.org");
        assertTrue(db.list().isEmpty());
      }
    }
  }
}
